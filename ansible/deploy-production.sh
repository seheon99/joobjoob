#!/usr/bin/env bash
set -euo pipefail

commit=$1
api_digest=$2
web_digest=$3
source_dir=$4
[[ "$commit" =~ ^[0-9a-f]{40}$ ]]
[[ "$api_digest" =~ ^sha256:[0-9a-f]{64}$ ]]
[[ "$web_digest" =~ ^sha256:[0-9a-f]{64}$ ]]

cd /srv/apps/joobjoob
exec 9>>.deployment.lock
flock 9

exec ansible-playbook -i "$source_dir/ansible/inventory.yml" "$source_dir/ansible/site.yml" \
  -e "joobjoob_commit=$commit joobjoob_api_digest=$api_digest joobjoob_web_digest=$web_digest stalwart_mode=apply" \
  -e "joobjoob_settings_file=$source_dir/settings.json"
