#!/usr/bin/env python3
import json
import os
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
    env.update({key: value for key, value in values.items() if value is not None})
    os.execvpe(sys.argv[1], sys.argv[1:], env)


if __name__ == "__main__":
    main()
