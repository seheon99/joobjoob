"""Make sure the deployment can sign in to Stalwart with its own administrator account.

When the sign-in is refused, the mail container is recreated with a one-time recovery administrator, which creates the
account or resets its password, and is then recreated without it.
https://stalw.art/docs/auth/authorization/administrator/#first-and-recovery-administrators
"""

import os
import secrets
import subprocess
import sys
from urllib.error import HTTPError

from production_health import jmap, probe


def signs_in():
    try:
        probe()
        return True
    except HTTPError as error:
        if error.code != 401:
            raise
        return False


def recreate_mail(compose, **environment):
    command = [*compose, "up", "--detach", "--no-deps", "--wait", "--wait-timeout", "120", "joobjoob-mail"]
    if subprocess.run(command, env=os.environ | environment, capture_output=True).returncode:
        raise RuntimeError("Could not recreate the mail container")


def save_account(recovery):
    def call(method, arguments):
        (name, result, _), = jmap([[method, arguments, "0"]], recovery)
        if name != method or result.get("notCreated") or result.get("notUpdated"):
            raise RuntimeError(f"Stalwart refused {method}")
        return result

    name, domain = os.environ["STALWART_USER"].split("@")
    password = {"credentials": {"0": {"@type": "Password", "secret": os.environ["STALWART_PASSWORD"]}}}
    domains = call("x:Domain/query", {"filter": {"name": domain}})["ids"]
    domain_id = domains[0] if domains else (
        call("x:Domain/set", {"create": {"domain": {"name": domain}}})["created"]["domain"]["id"])

    ids = call("x:Account/query", {"filter": {"name": name}})["ids"]
    accounts = [item for item in call("x:Account/get", {"ids": ids})["list"] if item["domainId"] == domain_id]
    if not accounts:
        call("x:Account/set", {"create": {"account": {
            "@type": "User", "name": name, "domainId": domain_id, "description": "Joobjoob deployment",
            "roles": {"@type": "Admin"}, **password,
        }}})
    elif accounts[0].get("roles") == {"@type": "Admin"}:
        call("x:Account/set", {"update": {accounts[0]["id"]: password}})
    else:
        raise RuntimeError(f"{name} exists but is not an administrator")


def main():
    compose = sys.argv[1:]
    if signs_in():
        print("unchanged")
        return

    recovery = "joobjoob-recovery:" + secrets.token_urlsafe(32)
    try:
        recreate_mail(compose, STALWART_RECOVERY_ADMIN=recovery)
        save_account(recovery)
    finally:
        recreate_mail(compose)
    if not signs_in():
        raise RuntimeError("Stalwart still refuses the management account")
    print("changed")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, KeyError) as error:
        sys.exit(str(error))
