"""Record or check a fingerprint of the managed Stalwart configuration."""

import hashlib
import json
import re
import sys
from pathlib import Path
from urllib.error import HTTPError, URLError

sys.dont_write_bytecode = True


def load_stalwart(ansible_dir):
    sys.path.insert(0, str(ansible_dir / "roles/stalwart/files"))
    import configure

    return configure


def fingerprint(stalwart, singletons, collections):
    settings = stalwart.get_objects(singletons, ids=["singleton"])
    settings.update(stalwart.get_objects(collections))
    for items in settings.values():
        items.sort(key=lambda item: json.dumps(item, sort_keys=True))
    payload = json.dumps(settings, sort_keys=True, separators=(",", ":")).encode()
    return hashlib.sha256(payload).hexdigest()


def probe(stalwart):
    echo = {"probe": "production"}
    if stalwart.jmap([["Core/echo", echo, "health"]]) != [["Core/echo", echo, "health"]]:
        raise RuntimeError("Unexpected JMAP response")


def baseline(objects):
    stalwart = load_stalwart(Path(__file__).resolve().parent)
    probe(stalwart)
    descriptions = [line.split() for line in stalwart.cli("describe").splitlines() if line.strip()]
    singletons = {fields[0] for fields in descriptions if fields[-1] == "[singleton]"}
    singleton_names = sorted(singletons.intersection(objects))
    collections = sorted(set(objects) - singletons)
    print(json.dumps({
        "singletons": singleton_names,
        "collections": collections,
        "fingerprint": fingerprint(stalwart, singleton_names, collections),
    }))


def check():
    result = {"revision": "unavailable", "jmap": "unknown", "drift": "unknown"}
    try:
        manifest = json.loads(Path("release.json").read_text())
        revision = manifest["commit"]
        if not re.fullmatch(r"[0-9a-f]{40}", revision):
            raise ValueError("Invalid release revision")
        result["revision"] = revision
        stalwart = load_stalwart(Path(".releases") / revision)
        probe(stalwart)
        result["jmap"] = "healthy"
        bound = manifest.get("stalwart")
        if bound:
            current = fingerprint(stalwart, bound["singletons"], bound["collections"])
            result["drift"] = "none" if current == bound["fingerprint"] else "detected"
        else:
            result["drift"] = "baseline unavailable"
    except HTTPError:
        if result["jmap"] == "unknown":
            result["jmap"] = "HTTP error"
    except (URLError, TimeoutError, ConnectionError):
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
