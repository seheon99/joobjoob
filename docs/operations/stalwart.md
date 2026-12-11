# Stalwart deployment and verification

## Rollout

Use the pinned Stalwart image and the mail setup image from the repository Compose file. Build and publish the setup image from `apps/mail`, then set `JOOBJOOB_MAIL_SETUP_IMAGE_DIGEST` to the published digest. Create the mail and mail-setup environment files required by Compose. Keep the existing external mail data volume and take a consistent backup before upgrading it. Record the live server version before choosing a target image.

Using the Stalwart operator account, create a dedicated service account and issue a restricted API key for it. Store the key as `STALWART_API_KEY` in `/srv/apps/joobjoob/api/.env`. Use `STALWART_URL=http://joobjoob-mail:8080`. Keep operator credentials in the mail and mail-setup environment files. Remove `STALWART_ADMIN` from the API environment when switching to the new API image. Set the key’s permission mode to Replace and grant the following permissions:

- `authenticate`, `impersonate`, `emailReceive`
- `sysDomainQuery`, `sysAccountQuery`, `sysAccountCreate`
- `jmapEmailGet`, `jmapEmailChanges`, `jmapEmailQuery`, `jmapEmailUpdate`
- `jmapMailboxGet`, `jmapMailboxCreate`, `jmapBlobGet`

Addresses issued after rollout have a receive-only Stalwart account and a 256 MiB disk quota. Review existing accounts separately before changing their settings.

Constrain the Traefik API router to ``Host(`api.joobjoob.seheon.kr`) && (Path(`/v1`) || PathPrefix(`/v1/`))``. Its API upstream uses port 8080. Apply this route before enabling Stalwart’s webhook.

Configure a certificate valid for the MX hostname and confirm that the SMTP listener offers STARTTLS before exchanging test mail. The Compose health check tests HTTP readiness and local STARTTLS. The off-host check below verifies the certificate and forwarding.

## Install a SafeLine certificate

Stage the CA-issued chain and matching key in the Stalwart container's persistent
configuration volume at `/etc/stalwart/smtp-tls/fullchain.pem` and
`/etc/stalwart/smtp-tls/privkey.pem`. Give the Stalwart user read access and keep
the key private. Then run:

```sh
python3 apps/mail/initialize-smtp-certificate.py --project-directory /srv/apps/joobjoob
```

The script briefly recreates only Stalwart with a generated recovery password,
registers the file-backed certificate with the CLI, and recreates the service
again without the recovery credential. Run it once for initial registration.
After renewal, replace both staged files and reload the certificate or restart
Stalwart. Verify the presented certificate using the off-host STARTTLS check.

## Launch checks

- From an off-host network, resolve the MX and connect to its TCP port 25. Run `openssl s_client -starttls smtp -connect mail.joobjoob.seheon.kr:25 -servername mail.joobjoob.seheon.kr -verify_hostname mail.joobjoob.seheon.kr -verify_return_error`.
- Issue a fresh address using a test Joobjoob account. Send a unique message from an independent sender over TLS. Confirm it arrives in the test account. Check Stalwart's JMAP account record for the address, receive-only permissions and quota. Check the API response for the message and confirm it appears only under the receiving user.
- Check container network membership with `docker inspect`. For the Joobjoob stack, the mail network carries Stalwart, the setup job and the API. The database network carries Postgres and the API. Only the API and web frontend join the shared Traefik network. Check that Stalwart's ingest events reach `http://joobjoob-api:8080/internal/stalwart/events` and that the public proxy has no route to that path.
- Download the test message's original JMAP blob and record its SHA-256 checksum. Use a consistent RocksDB backup. If taking a file copy, stop Stalwart first and copy the entire database directory. Restore into a fresh volume on an isolated network with no published ports and no route to the live API. Download the restored test message's original blob and compare its checksum to the original.
