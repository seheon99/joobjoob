"""Inventory and apply the dedicated Stalwart server through its management API."""

import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import urllib.request
from base64 import b64encode

HERE = Path(__file__).resolve().parent
IMAGE = "stalwartlabs/cli:1.0.14"
CAPABILITIES = ["urn:ietf:params:jmap:core", "urn:stalwart:jmap"]


def cli(*args, plan=None):
    command = [
        "docker", "run", "--rm", "-i", "--network", "host",
        "-e", "STALWART_URL", "-e", "STALWART_USER", "-e", "STALWART_PASSWORD",
        IMAGE, "--no-color", *args,
    ]
    result = subprocess.run(command, input=plan, text=True, capture_output=True)
    if result.returncode:
        raise RuntimeError(f"Stalwart CLI {args[0]} failed (exit {result.returncode})")
    return result.stdout


def records(data):
    return [json.loads(line) for line in data.splitlines() if line.strip()]


def ndjson(items):
    return "".join(json.dumps(item, sort_keys=True) + "\n" for item in items)


def existing_singletons(names):
    url = os.environ["STALWART_URL"].rstrip("/") + "/jmap/"
    credentials = os.environ["STALWART_USER"] + ":" + os.environ["STALWART_PASSWORD"]
    headers = {
        "Authorization": "Basic " + b64encode(credentials.encode()).decode(),
        "Content-Type": "application/json",
    }
    present = []
    for start in range(0, len(names), 10):
        methods = [[f"x:{name}/get", {"ids": ["singleton"]}, name] for name in names[start:start + 10]]
        body = json.dumps({"using": CAPABILITIES, "methodCalls": methods}).encode()
        with urllib.request.urlopen(urllib.request.Request(url, body, headers), timeout=30) as response:
            results = json.load(response)["methodResponses"]
        if [item[0] for item in results] != [item[0] for item in methods]:
            raise RuntimeError("Stalwart did not return the requested settings")
        present.extend(name for _, result, name in results if result["list"])
    return present


def inventory(objects):
    descriptions = [line.split() for line in cli("describe").splitlines() if line.strip()]
    singletons = {fields[0] for fields in descriptions if fields[-1] == "[singleton]"}
    present = set(existing_singletons(sorted(singletons.intersection(objects))))
    selection = [name for name in objects if name not in singletons or name in present]
    return records(cli("snapshot", "--quiet", "--allow-unresolved", "Account,PublicKey,SymmetricKey", *selection))


def probe(container, url):
    # Run the POST inside Stalwart's network namespace. An empty batch cannot trigger a mail sync.
    result = subprocess.run(
        ["docker", "exec", container, "curl", "--max-time", "10", "--silent", "--output", "/dev/null",
         "--write-out", "%{http_code}", "--header", "Content-Type: application/json",
         "--data", '{"events":[]}', url],
        text=True, capture_output=True,
    )
    if result.returncode or result.stdout != "204":
        raise RuntimeError("Stalwart could not POST to the backend webhook on the shared Docker network")


def main():
    mode, container, approval, *objects = sys.argv[1:]
    config = HERE / "config.ndjson"
    if mode not in {"inventory", "review", "apply"}:
        raise ValueError(f"Unknown Stalwart operation: {mode}")
    if mode != "inventory" and not config.is_file():
        raise RuntimeError("Commit the reviewed inventory as deploy/stalwart/config.ndjson before applying")

    live = inventory(objects)
    if mode == "inventory":
        sys.stdout.write(ndjson(live))
        return

    desired = records(config.read_text())
    if not desired or any(
        op["object"] not in objects or op["object"] == "WebHook"
        or op["@type"] not in {"upsert", "update"} for op in desired
    ):
        raise RuntimeError("config.ndjson must contain the reviewed server settings from inventory")
    webhook, = records((HERE / "webhook.ndjson").read_text())
    desired.append(webhook)
    cli("apply", "--stdin", "--dry-run", plan=ndjson(desired))

    live_hooks = [op for op in live if op["object"] == "WebHook"]
    urls = {item["url"] for op in live_hooks for item in op["value"].values()}
    url, = (item["url"] for item in webhook["value"].values())
    digest = hashlib.sha256(ndjson(live_hooks + [webhook]).encode()).hexdigest()
    removals = len(urls - {url})
    if removals and approval != digest:
        message = f"Review {removals} webhook removal(s) against the inventory. Approval digest: {digest}"
        if mode == "review":
            print(message)
            return
        raise RuntimeError(message)
    if mode == "review":
        print(f"Plan is valid. Webhook removals: {removals}")
        return

    probe(container, url)
    # CLI update operations always write. Keep upserts so their aliases remain
    # available to changed operations, and let the CLI skip equivalent upserts.
    plan = ndjson(op for op in desired if op["@type"] != "update" or op not in live)
    result = records(cli("apply", "--stdin", "--json", plan=plan))[-1]["done"]
    changed = any(result[key] for key in ("created", "updated", "destroyed"))
    if changed:
        cli("create", "Action/ReloadSettings")
    probe(container, url)
    print("changed" if changed else "unchanged")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, KeyError) as error:
        sys.exit(str(error))
