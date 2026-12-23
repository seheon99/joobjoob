#!/usr/bin/env python3
import json
import os
import re
import subprocess
import sys


def main():
    keys = (
        "STALWART_URL",
        "STALWART_USER",
        "STALWART_PASSWORD",
        "STALWART_MAIL_DOMAIN",
        "STALWART_REMOVAL_APPROVAL",
    )
    project = {
        "services": {
            "production-env": {
                "image": "scratch",
                "environment": dict.fromkeys(keys),
            }
        }
    }
    env = {key: value for key, value in os.environ.items() if key not in keys}
    config = subprocess.run(
        ["docker", "compose", "--env-file", ".env", "-f", "-", "config", "--format", "json"],
        input=json.dumps(project),
        capture_output=True,
        text=True,
        env=env,
    )
    if config.returncode:
        sys.exit("Could not read the production .env file through Docker Compose.")

    # Compose escapes dollar signs so its rendered config can be interpolated again.
    project = json.loads(config.stdout.replace("$$", "$"))
    values = project["services"]["production-env"]["environment"]
    for key in ("STALWART_URL", "STALWART_USER", "STALWART_PASSWORD"):
        if not values.get(key):
            sys.exit(f"Set {key} in the production .env file.")

    command = sys.argv[1:]
    if command[0] == "--deploy":
        command = command[1:]
        domain = values.get("STALWART_MAIL_DOMAIN") or ""
        label = r"[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"
        if len(domain) > 253 or not re.fullmatch(rf"{label}(?:\.{label})+", domain):
            sys.exit("Set STALWART_MAIL_DOMAIN to a fully qualified DNS name in the production .env file.")
        approval = values.get("STALWART_REMOVAL_APPROVAL")
        if approval and not re.fullmatch(r"[0-9a-f]{64}", approval):
            sys.exit("STALWART_REMOVAL_APPROVAL must be a lowercase SHA-256 digest.")

    env.update({key: value for key, value in values.items() if value is not None})
    os.execvpe(command[0], command, env)


if __name__ == "__main__":
    main()
