#!/usr/bin/env python3
import json
import os
import re
import subprocess
import sys


def read_environment(files, services, env):
    services = {name: {"image": "scratch", **settings} for name, settings in services.items()}
    command = ["docker", "compose"]
    for file in files:
        command.extend(["--env-file", file])
    command.extend(["-f", "-", "config", "--format", "json"])
    config = subprocess.run(
        command,
        input=json.dumps({"services": services}),
        capture_output=True,
        text=True,
        env=env,
    )
    if config.returncode:
        sys.exit("Could not read the production environment files through Docker Compose.")

    # Compose escapes dollar signs so its rendered config can be interpolated again.
    project = json.loads(config.stdout.replace("$$", "$"))
    return {
        name: service.get("environment", {})
        for name, service in project["services"].items()
    }


def main():
    credentials = ("STALWART_URL", "STALWART_USER", "STALWART_PASSWORD")
    shared_keys = (
        "DATABASE_USERNAME",
        "DATABASE_PASSWORD",
        "STALWART_MAIL_DOMAIN",
        "STALWART_REMOVAL_APPROVAL",
    )
    env = {
        key: value
        for key, value in os.environ.items()
        if key not in credentials + shared_keys
    }
    loaded = read_environment(
        (".env",),
        {
            "shared-env": {"environment": dict.fromkeys(shared_keys)},
            "mail-env": {"env_file": [".mail.env"]},
        },
        env,
    )
    mail = loaded["mail-env"]
    for key in credentials:
        if not mail.get(key):
            sys.exit(f"Set {key} in .mail.env.")

    command = sys.argv[1:]
    if command[0] == "--deploy":
        command = command[1:]
        shared = loaded["shared-env"]
        if not shared.get("DATABASE_PASSWORD"):
            sys.exit("Set DATABASE_PASSWORD in .env.")
        domain = shared.get("STALWART_MAIL_DOMAIN") or ""
        label = r"[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"
        if len(domain) > 253 or not re.fullmatch(rf"{label}(?:\.{label})+", domain):
            sys.exit("Set STALWART_MAIL_DOMAIN to a fully qualified DNS name in the production .env file.")
        approval = shared.get("STALWART_REMOVAL_APPROVAL")
        if approval and not re.fullmatch(r"[0-9a-f]{64}", approval):
            sys.exit("STALWART_REMOVAL_APPROVAL must be a lowercase SHA-256 digest.")
        env.update({key: value for key, value in shared.items() if value is not None})
        env["DATABASE_USERNAME"] = shared.get("DATABASE_USERNAME") or "postgres"
        read_environment(
            (".api.env", ".database.env", ".mail.env", ".env"),
            {"web-env": {"env_file": [{"path": ".web.env", "required": False}]}},
            env,
        )

    env.update({key: mail[key] for key in credentials})
    os.execvpe(command[0], command, env)


if __name__ == "__main__":
    main()
