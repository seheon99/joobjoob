# Stalwart configuration

Compose runs Stalwart with the [RocksDB bootstrap file](bootstrap.json) and
connects it to the private mail network. The [Ansible playbook](apply.yaml)
reviews and applies Stalwart settings. Run these commands from the repository
root on the Docker host with Ansible Core and Python 3. Export
`STALWART_URL`, `STALWART_USER`, and `STALWART_PASSWORD` through the deployment
secret store. Use a recovery administrator and a host-reachable management URL
such as `http://127.0.0.1:8888` after deploying the repository Compose file.
The pinned Stalwart CLI container uses the host network to reach this URL.

## First inventory and review

1. Capture the live server before changing Compose or Stalwart.

   ```sh
   ansible-playbook deploy/stalwart/apply.yaml -e stalwart_mode=inventory \
     -e stalwart_inventory_path=/tmp/joobjoob-stalwart-inventory.ndjson
   ```

2. Review the private inventory. Save the server settings as
   `deploy/stalwart/config.ndjson` and commit the reviewed file. Remove its
   `WebHook` entries. Git declares the complete webhook list separately in
   `deploy/stalwart/webhook.ndjson`. Compare the live webhook URLs against that
   list and review every removed endpoint. Give edited collection entries a
   stable `matchOn` when the snapshot supplies none. For example, a changed
   tracer without a match key would create a second tracer.
3. Check for credentials in free-text fields such as URLs, HTTP headers, and
   scripts. The CLI strips schema-defined secret fields, but these free-text
   fields still require review. Keep accounts, account credentials, mailboxes,
   messages, and key material outside Git. Keep existing server-side secrets
   in place. If a new object requires a secret, provision it securely before
   applying the reviewed settings. Keep the inventory file private.
4. Validate the assembled plan and review the removal digest.

   ```sh
   ansible-playbook deploy/stalwart/apply.yaml
   ```

The inventory covers the settings listed in [objects.yaml](objects.yaml).
It captures existing objects and configured singletons. Non-webhook collections
use upserts, so removals from those collections require an explicit operational
change. This keeps domain removal, which can affect runtime accounts, outside
the apply.

## Apply and verify

Deploy the repository Compose layout first so `joobjoob-mail` and
`joobjoob-api` share the mail network. Set `SERVER_PORT=8000` in the API environment. Run
the playbook from the revision containing the reviewed inventory.

```sh
ansible-playbook deploy/stalwart/apply.yaml -e stalwart_mode=apply
```

For reviewed webhook removals, include
`-e stalwart_removal_approval=<digest-from-review>`. A change to the live
webhook inventory invalidates the digest. Avoid editing server settings
through the UI or CLI while the playbook runs. The playbook validates the plan,
checks that Stalwart can deliver an empty webhook POST directly to the API,
and reloads settings when the CLI reports changes. If an apply is interrupted,
rerun it with the same deployment account and management URL so it can
complete the pending reload. Run it again and check for
`changed=0`. The POST checks routing and the backend handler. To verify event
generation after cutover, send one test message to a designated test mailbox
and confirm its ingestion in Joobjoob.
