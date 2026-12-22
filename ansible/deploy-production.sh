#!/usr/bin/env bash
set -euo pipefail

commit=$1
api_digest=$2
web_digest=$3
[[ "$commit" =~ ^[0-9a-f]{40}$ ]]
[[ "$api_digest" =~ ^sha256:[0-9a-f]{64}$ ]]
[[ "$web_digest" =~ ^sha256:[0-9a-f]{64}$ ]]

cd /srv/apps/joobjoob
exec 9>>.deployment.lock
flock 9
source_dir=$4
test -s "$source_dir/ansible/roles/stalwart/files/config.ndjson"

# Credentials are provisioned on Fedora by the operator.
set -a
source ./.stalwart-admin.env
set +a
approval=${STALWART_REMOVAL_APPROVAL:-}
[[ -z "$approval" || "$approval" =~ ^[0-9a-f]{64}$ ]]

# Retain the exact inputs used for drift checks, including across failed deployments.
mkdir -p .releases
if [[ ! -d ".releases/$commit" ]]; then
  staged=$(mktemp -d .releases/staged.XXXXXX)
  cp -r "$source_dir/ansible/." "$staged/"
  mv "$staged" ".releases/$commit"
fi
install -D -m 0644 "$source_dir/ansible/roles/stalwart/files/bootstrap.json" \
  ansible/roles/stalwart/files/bootstrap.json
install -m 0644 "$source_dir/compose.yaml" compose.yaml

ansible-playbook -i "$source_dir/ansible/inventory.yml" "$source_dir/ansible/site.yml" \
  -e "joobjoob_commit=$commit joobjoob_api_digest=$api_digest joobjoob_web_digest=$web_digest stalwart_mode=apply" \
  -e "stalwart_removal_approval=$approval"
