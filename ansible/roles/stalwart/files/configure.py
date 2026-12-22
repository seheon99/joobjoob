"""Inventory and apply the dedicated Stalwart server through its management API."""

import fcntl
import hashlib
import json
import os
import subprocess
import sys
import urllib.request
from base64 import b64encode
from pathlib import Path

HERE = Path(__file__).resolve().parent
IMAGE = "stalwartlabs/cli:1.0.14"
CAPABILITIES = ["urn:ietf:params:jmap:core", "urn:stalwart:jmap"]


def cli(*args, plan=None):
    command = [
        "docker", "run", "--rm", "--network", "host",
        *(["-i"] if plan is not None else []),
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


def references(value):
    if isinstance(value, dict):
        for key, item in value.items():
            yield from references(key)
            yield from references(item)
    elif isinstance(value, list):
        for item in value:
            yield from references(item)
    elif isinstance(value, str) and value.startswith("#"):
        yield value[1:]


def changed_operations(desired, live):
    # Stalwart CLI v1.0.14 sends updates for matching upserts, even when unchanged.
    # Retain unchanged producers only when a changed operation needs their aliases.
    required = set()
    changes = []
    for operation in reversed(desired):
        if operation in live and (
            operation["@type"] != "upsert" or required.isdisjoint(operation["value"])
        ):
            continue
        changes.append(operation)
        required.update(references(operation["value"]))
    return list(reversed(changes))


def jmap(methods):
    url = os.environ["STALWART_URL"].rstrip("/") + "/jmap/"
    credentials = os.environ["STALWART_USER"] + ":" + os.environ["STALWART_PASSWORD"]
    headers = {
        "Authorization": "Basic " + b64encode(credentials.encode()).decode(),
        "Content-Type": "application/json",
    }
    body = json.dumps({"using": CAPABILITIES, "methodCalls": methods}).encode()
    with urllib.request.urlopen(urllib.request.Request(url, body, headers), timeout=30) as response:
        return json.load(response)["methodResponses"]


def get_objects(names, **arguments):
    objects = {}
    for start in range(0, len(names), 10):
        methods = [[f"x:{name}/get", arguments, name] for name in names[start:start + 10]]
        results = jmap(methods)
        if [item[0] for item in results] != [item[0] for item in methods]:
            raise RuntimeError("Stalwart did not return the requested settings")
        objects.update((name, result["list"]) for _, result, name in results)
    return objects


def inventory(objects):
    descriptions = [line.split() for line in cli("describe").splitlines() if line.strip()]
    singletons = {fields[0] for fields in descriptions if fields[-1] == "[singleton]"}
    settings = get_objects(sorted(singletons.intersection(objects)), ids=["singleton"])
    present = {name for name, items in settings.items() if items}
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


def configure(mode, container, approval, objects, reload_pending=None):
    config = HERE / "config.ndjson"
    if mode != "inventory" and not config.is_file():
        raise RuntimeError("Commit the reviewed inventory as ansible/roles/stalwart/files/config.ndjson before applying")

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
    cli("apply", "--stdin", "--dry-run", plan=ndjson(desired + [webhook]))

    live_hooks = [op for op in live if op["object"] == "WebHook"]
    current_hooks = [item for op in live_hooks for item in op["value"].values()]
    target_hook, = webhook["value"].values()
    url = target_hook["url"]
    digest = hashlib.sha256(ndjson(live_hooks + [webhook]).encode()).hexdigest()
    removals = len(current_hooks) - int(any(item["url"] == url for item in current_hooks))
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
    changes = changed_operations(desired, live)
    if len(current_hooks) != 1 or any(current_hooks[0].get(key) != value for key, value in target_hook.items()):
        changes.append(webhook)

    retry_reload = reload_pending.exists()
    changed = False
    if changes:
        reload_pending.touch(mode=0o600)
        result = records(cli("apply", "--stdin", "--json", plan=ndjson(changes)))[-1]["done"]
        changed = any(result[key] for key in ("created", "updated", "destroyed"))
    if changed or retry_reload:
        cli("create", "Action/ReloadSettings", "--json", "{}")
    reload_pending.unlink(missing_ok=True)
    webhooks = get_objects(["WebHook"], properties=["url"])["WebHook"]
    if [item["url"] for item in webhooks] != [url]:
        raise RuntimeError("Stalwart did not converge to the declared webhook list")
    probe(container, url)
    print("changed" if changed or retry_reload else "unchanged")


def main():
    mode, container, approval, *objects = sys.argv[1:]
    if mode in {"inventory", "review"}:
        configure(mode, container, approval, objects)
        return
    if mode != "apply":
        raise ValueError(f"Unknown Stalwart operation: {mode}")

    cache = Path(os.environ.get("XDG_CACHE_HOME") or Path.home() / ".cache")
    target = hashlib.sha256(os.environ["STALWART_URL"].rstrip("/").encode()).hexdigest()
    state = cache / "joobjoob" / "stalwart" / target
    state.mkdir(mode=0o700, parents=True, exist_ok=True)
    with (state / "apply.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        configure(mode, container, approval, objects, state / "reload-pending")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, KeyError) as error:
        sys.exit(str(error))
