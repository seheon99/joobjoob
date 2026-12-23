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

exec python3 "$source_dir/ansible/with-production-env.py" --deploy bash -euc '
  source_dir=$1
  install -D -m 0644 "$source_dir/ansible/roles/stalwart/files/bootstrap.json" \
    ansible/roles/stalwart/files/bootstrap.json
  install -m 0644 "$source_dir/compose.yaml" compose.yaml
  exec ansible-playbook -i "$source_dir/ansible/inventory.yml" "$source_dir/ansible/site.yml" -e "$2"
' deploy-production "$source_dir" \
  "joobjoob_commit=$commit joobjoob_api_digest=$api_digest joobjoob_web_digest=$web_digest stalwart_mode=apply"
