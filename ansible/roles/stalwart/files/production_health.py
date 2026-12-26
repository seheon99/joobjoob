"""Record or check a fingerprint of the managed Stalwart configuration."""

import hashlib
import json
import os
import re
import sys
import urllib.request
from base64 import b64encode
from pathlib import Path
from urllib.error import HTTPError, URLError

CAPABILITIES = ["urn:ietf:params:jmap:core", "urn:stalwart:jmap"]


if "JOOBJOOB_SETTINGS_FILE" in os.environ:
    settings = json.loads(Path(os.environ["JOOBJOOB_SETTINGS_FILE"]).read_text())
    os.environ["STALWART_PASSWORD"] = settings["STALWART_PASSWORD"]


def basic(credentials):
    return "Basic " + b64encode(credentials.encode()).decode()


def jmap(methods, authorization=None):
    url = os.environ["STALWART_URL"].rstrip("/") + "/jmap/"
    headers = {
        "Authorization": authorization or basic(os.environ["STALWART_USER"] + ":" + os.environ["STALWART_PASSWORD"]),
        "Content-Type": "application/json",
    }
    body = json.dumps({"using": CAPABILITIES, "methodCalls": methods}).encode()
    with urllib.request.urlopen(urllib.request.Request(url, body, headers), timeout=30) as response:
        return json.load(response)["methodResponses"]


def get_objects(names, **arguments):
    objects = {}
    for start in range(0, len(names), 10):
        methods = [[f"x:{name}/get", arguments, name] for name in names[start:start + 10]]
        results = {name: (answer, result) for answer, result, name in jmap(methods)}
        for method, _, name in methods:
            answer, result = results.get(name, ("nothing", {}))
            if answer != method:
                raise RuntimeError(
                    f"Stalwart answered {method} with {answer}: {result.get('type')}: {result.get('description')}")
            objects[name] = result["list"]
    return objects


def collection(stalwart_object):
    items = []
    position = 0
    method = f"x:{stalwart_object}/query"
    while True:
        responses = jmap([[method, {"position": position, "limit": 10}, "page"]])
        name, page, _ = responses[0]
        if name != method or page["position"] != position:
            raise RuntimeError("Stalwart did not return the requested page")
        ids = page["ids"]
        if not ids:
            return items
        batch = get_objects([stalwart_object], ids=ids)[stalwart_object]
        if {item["id"] for item in batch} != set(ids):
            raise RuntimeError("Stalwart collection changed or returned an incomplete page")
        items.extend(batch)
        position += len(ids)


def fingerprint(singletons, collections):
    settings = get_objects(singletons, ids=["singleton"])
    settings.update((name, collection(name)) for name in collections)
    for items in settings.values():
        items.sort(key=lambda item: json.dumps(item, sort_keys=True))
    payload = json.dumps(settings, sort_keys=True, separators=(",", ":")).encode()
    return hashlib.sha256(payload).hexdigest()


def probe():
    echo = {"probe": "production"}
    if jmap([["Core/echo", echo, "health"]]) != [["Core/echo", echo, "health"]]:
        raise RuntimeError("Unexpected JMAP response")


def baseline(objects):
    from configure import singleton_objects

    probe()
    singletons = set(objects).intersection(singleton_objects())
    singleton_names = sorted(singletons)
    collections = sorted(set(objects) - singletons)
    print(json.dumps({
        "singletons": singleton_names,
        "collections": collections,
        "fingerprint": fingerprint(singleton_names, collections),
    }))


def check():
    result = {"revision": "unavailable", "jmap": "unknown", "drift": "unknown"}
    try:
        manifest = json.loads(Path("release.json").read_text())
        revision = manifest["commit"]
        if not re.fullmatch(r"[0-9a-f]{40}", revision):
            raise ValueError("Invalid release revision")
        result["revision"] = revision
        probe()
        result["jmap"] = "healthy"
        baseline = manifest.get("stalwart")
        if baseline:
            current = fingerprint(baseline["singletons"], baseline["collections"])
            result["drift"] = "none" if current == baseline["fingerprint"] else "detected"
        else:
            result["drift"] = "baseline unavailable"
    except HTTPError:
        if result["jmap"] == "unknown":
            result["jmap"] = "HTTP error"
    except (URLError, TimeoutError, ConnectionError):
        if result["jmap"] == "unknown":
            result["jmap"] = "unreachable"
    except (ImportError, OSError, KeyError, ValueError, RuntimeError, TypeError):
        pass

    print(json.dumps(result))
    return 0 if result["jmap"] == "healthy" and result["drift"] == "none" else 1


if __name__ == "__main__":
    if sys.argv[1:] and sys.argv[1] == "baseline":
        baseline(sys.argv[2:])
    else:
        sys.exit(check())
