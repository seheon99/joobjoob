"""Make sure Stalwart has the two accounts Joobjoob uses, and that .api.env holds a working key for the API.

The deployment signs in with its own administrator account. When the sign-in is refused, the mail container is recreated
with a one-time recovery administrator, which creates the account or resets its password, and is then recreated without
it. https://stalw.art/docs/auth/authorization/administrator/#first-and-recovery-administrators

The API's account has no password and only the permissions below. Its key is created once and then reused, because
Stalwart shows a key only when it creates it. https://stalw.art/docs/auth/authentication/api-key/
"""

import os
import re
import secrets
import subprocess
import sys
from pathlib import Path
from urllib.error import HTTPError

from production_health import basic, jmap, probe

API_ENVIRONMENT = Path(".api.env")
API_KEY_LINE = re.compile(r'^STALWART_API_KEY="(.*)"$', re.M)
API_ACCOUNT = "joobjoob-api"
# What mail/internal/Stalwart.java calls. An account can only be created by one holding all of its permissions, so
# emailReceive is here for the accounts of personal addresses.
API_ACCESS = {
    "roles": {"@type": "Custom", "roleIds": {}},
    "permissions": {"@type": "Merge", "disabledPermissions": {}, "enabledPermissions": dict.fromkeys((
        "authenticate", "impersonate", "emailReceive",
        "sysDomainQuery", "sysAccountQuery", "sysAccountGet", "sysAccountCreate",
        "jmapEmailGet", "jmapEmailChanges", "jmapEmailQuery", "jmapEmailUpdate", "jmapEmailDestroy",
        "jmapMailboxGet", "jmapMailboxCreate", "jmapBlobGet",
    ), True)},
}


def accepted(request):
    try:
        request()
        return True
    except HTTPError as error:
        if error.code != 401:
            raise
        return False


def call(method, arguments, authorization=None):
    (name, result, _), = jmap([[method, arguments, "0"]], authorization)
    if name != method or any(result.get(key) for key in ("notCreated", "notUpdated", "notDestroyed")):
        raise RuntimeError(f"Stalwart refused {method}")
    return result


def create(kind, value, authorization=None, **arguments):
    result = call(f"x:{kind}/set", {**arguments, "create": {"new": value}}, authorization)
    return result["created"]["new"]


def find_account(name, domain, authorization=None):
    """The domain's id, created if missing, and the account called name in it, or None."""
    domains = call("x:Domain/query", {"filter": {"name": domain}}, authorization)["ids"]
    domain_id = domains[0] if domains else create("Domain", {
        "name": domain, "subAddressing": {"@type": "Disabled"},
    }, authorization)["id"]
    if domains:
        current = call("x:Domain/get", {"ids": [domain_id]}, authorization)["list"][0]
        if current.get("subAddressing") != {"@type": "Disabled"}:
            call("x:Domain/set", {"update": {
                domain_id: {"subAddressing": {"@type": "Disabled"}},
            }}, authorization)
    ids = call("x:Account/query", {"filter": {"name": name}}, authorization)["ids"]
    accounts = call("x:Account/get", {"ids": ids}, authorization)["list"]
    return domain_id, next((item for item in accounts if item["domainId"] == domain_id), None)


def recreate_mail(compose, **environment):
    command = [*compose, "up", "--detach", "--no-deps", "--wait", "--wait-timeout", "120", "joobjoob-mail"]
    if subprocess.run(command, env=os.environ | environment, capture_output=True).returncode:
        raise RuntimeError("Could not recreate the mail container")


def save_management_account(name, domain, authorization):
    password = {"credentials": {"0": {"@type": "Password", "secret": os.environ["STALWART_PASSWORD"]}}}
    domain_id, account = find_account(name, domain, authorization)
    if not account:
        create("Account", {
            "@type": "User", "name": name, "domainId": domain_id, "description": "Joobjoob deployment",
            "roles": {"@type": "Admin"}, **password,
        }, authorization)
    elif account.get("roles") == {"@type": "Admin"}:
        call("x:Account/set", {"update": {account["id"]: password}}, authorization)
    else:
        raise RuntimeError(f"{name} exists but is not an administrator")


def ensure_management_account(compose, name, domain):
    if accepted(probe):
        return False
    recovery = "joobjoob-recovery:" + secrets.token_urlsafe(32)
    try:
        recreate_mail(compose, STALWART_RECOVERY_ADMIN=recovery)
        save_management_account(name, domain, basic(recovery))
    finally:
        recreate_mail(compose)
    if not accepted(probe):
        raise RuntimeError("Stalwart still refuses the management account")
    return True


def ensure_api_key(domain):
    changed = False
    domain_id, account = find_account(API_ACCOUNT, domain)
    if not account:
        account = create("Account", {
            "@type": "User", "name": API_ACCOUNT, "domainId": domain_id, "description": "Joobjoob API", **API_ACCESS})
        changed = True
    elif any(account.get(key) != value for key, value in API_ACCESS.items()):
        call("x:Account/set", {"update": {account["id"]: API_ACCESS}})
        changed = True

    environment = API_ENVIRONMENT.read_text()
    key = API_KEY_LINE.search(environment)[1]
    # Any answer but 401 means Stalwart knows the key; the API's account may not use Core/echo.
    if key and accepted(lambda: jmap([["Core/echo", {}, "0"]], f"Bearer {key}")):
        return changed

    old = call("x:ApiKey/query", {"accountId": account["id"]})["ids"]
    key = create("ApiKey", {"description": "Joobjoob API"}, accountId=account["id"])["secret"]
    if not re.fullmatch(r"[\w-]+", key):  # URL-safe Base64, which needs no escaping in the file
        raise RuntimeError("Stalwart returned an API key in an unknown format")
    # In place, because the deploy account cannot create or rename files here.
    API_ENVIRONMENT.write_text(API_KEY_LINE.sub(f'STALWART_API_KEY="{key}"', environment))
    if old:
        call("x:ApiKey/set", {"accountId": account["id"], "destroy": old})
    return True


def main():
    name, domain = os.environ["STALWART_USER"].split("@")
    changed = ensure_management_account(sys.argv[1:], name, domain)
    changed = ensure_api_key(domain) or changed
    print("changed" if changed else "unchanged")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, KeyError) as error:
        sys.exit(str(error))
