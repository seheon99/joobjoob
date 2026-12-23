#!/usr/bin/env python3
import json
import os
import re
import subprocess
import sys


def read_environment(files, keys, env, *, validate_web=False):
    services = {
        "production-env": {"image": "scratch", "environment": dict.fromkeys(keys)}
    }
    if validate_web:
        services["web-env"] = {
            "image": "scratch",
            "env_file": [{"path": ".web.env", "required": False}],
        }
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
        filenames = (*files, ".web.env (if present)") if validate_web else files
        sys.exit(f"Could not read production environment files: {', '.join(filenames)}.")

    # Compose escapes dollar signs so its rendered config can be interpolated again.
    project = json.loads(config.stdout.replace("$$", "$"))
    return project["services"]["production-env"].get("environment", {})


def main():
    credentials = ("STALWART_URL", "STALWART_USER", "STALWART_PASSWORD")
    deployment_keys = ("STALWART_MAIL_DOMAIN", "STALWART_REMOVAL_APPROVAL")
    env = {
        key: value
        for key, value in os.environ.items()
        if key not in credentials + deployment_keys
    }
    values = read_environment((".env", ".mail.env"), credentials, env)
    for key in credentials:
        if not values.get(key):
            sys.exit(f"Set {key} in .mail.env.")

    command = sys.argv[1:]
    if command[0] == "--deploy":
        command = command[1:]
        deployment = read_environment(
            (".api.env", ".database.env", ".mail.env", ".env"),
            ("DATABASE_PASSWORD", *deployment_keys),
            env,
            validate_web=True,
        )
        if not deployment.get("DATABASE_PASSWORD"):
            sys.exit("Set DATABASE_PASSWORD in .env.")
        domain = deployment.get("STALWART_MAIL_DOMAIN") or ""
        label = r"[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"
        if len(domain) > 253 or not re.fullmatch(rf"{label}(?:\.{label})+", domain):
            sys.exit("Set STALWART_MAIL_DOMAIN to a fully qualified DNS name in the production .env file.")
        approval = deployment.get("STALWART_REMOVAL_APPROVAL")
        if approval and not re.fullmatch(r"[0-9a-f]{64}", approval):
            sys.exit("STALWART_REMOVAL_APPROVAL must be a lowercase SHA-256 digest.")
        values.update({key: deployment.get(key) for key in deployment_keys})

    env.update({key: value for key, value in values.items() if value is not None})
    os.execvpe(command[0], command, env)


if __name__ == "__main__":
    main()
