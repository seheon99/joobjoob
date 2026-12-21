# Joobjoob deployment

The Ansible playbook [`apply.yaml`](apply.yaml) deploys the Joobjoob Compose
stack from explicit image digests. It verifies service health before it records
the result in the release manifest, so the manifest only reflects a deployment
that has been verified. Run these commands from the repository root on the
Docker host with Ansible Core and Python 3.

## Prerequisites

- Ansible Core and Python 3 installed on the host
- Docker Engine with the Compose plugin available to the running user
- Working directory at `{{ joobjoob_working_dir }}` (default
  `/srv/apps/joobjoob`) containing the repository's `compose.yaml`
- Secret env files in place: `api/.env`, `database/.env`, and `mail/.env`
- Outbound access to `ghcr.io` for image pulls

## Usage

Pass the git commit and both image digests as extra variables:

```sh
ansible-playbook deploy/joobjoob/apply.yaml \
  -e joobjoob_commit=<full-commit-sha> \
  -e joobjoob_api_digest=sha256:<64-hex-chars> \
  -e joobjoob_web_digest=sha256:<64-hex-chars>
```

The playbook:

1. Validates that all three variables are present and that the digests are
   well-formed.
2. Checks that the deployment directory and all secret env files exist. It
   does not create or modify them.
3. Writes `JOOBJOOB_API_IMAGE_DIGEST` and `JOOBJOOB_WEB_IMAGE_DIGEST` to
   `.env` in the working directory (creating the file if absent, preserving
   any existing lines).
4. Runs `docker compose up --detach --wait` with a timeout of 300 seconds
   (override with `-e joobjoob_wait_timeout=<seconds>`). The `--wait` flag
   blocks until every service with a health check reports healthy. If any
   service fails its health check or the timeout expires, the command fails
   and the manifest is not written.
5. Writes the release manifest atomically: the new JSON is staged at
   `release.json.next` and then renamed to `release.json` in a single
   `mv` call. A failure anywhere before this point leaves the previous
   `release.json` intact.

## Release manifest

The manifest at `{{ joobjoob_manifest_path }}` (default
`/srv/apps/joobjoob/release.json`) records the last verified deployment:

```json
{
    "commit": "<full-commit-sha>",
    "api_digest": "sha256:<64-hex-chars>",
    "web_digest": "sha256:<64-hex-chars>"
}
```

The manifest is written only after `docker compose up --wait` succeeds. A
failed apply or health check leaves the previous manifest intact, so it always
reflects the last state that was verified healthy.

## First deployment

The release manifest does not exist before the first deployment. Supply the
digests from the images that were built for the first release. The manifest
is created when that first deployment completes successfully.
