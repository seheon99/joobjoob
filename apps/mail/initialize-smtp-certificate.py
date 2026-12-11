#!/usr/bin/env python3
"""Register the staged SMTP certificate using a temporary Stalwart administrator."""

import argparse
import os
import pathlib
import secrets
import subprocess
import tempfile
import time

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--project-directory', type=pathlib.Path, default=pathlib.Path('/srv/apps/joobjoob'))
args = parser.parse_args()
root = args.project_directory.resolve()
compose = ['docker', 'compose', '--project-directory', root, '-f', f'{root}/compose.yaml']
up = ['up', '-d', '--no-deps', '--pull', 'never', 'joobjoob-mail']
container = subprocess.check_output(compose + ['ps', '-q', 'joobjoob-mail'], text=True).strip()
if not container:
    parser.error('the joobjoob-mail service must already be running')
for name in ('fullchain.pem', 'privkey.pem'):
    subprocess.run(['docker', 'exec', container, 'test', '-r', f'/etc/stalwart/smtp-tls/{name}'], check=True)
# Use the service's stable name across the two Compose recreates.
container = subprocess.check_output(['docker', 'inspect', '--format', '{{.Name}}', container],
                                    text=True).strip().lstrip('/')
cli = ['docker', 'run', '--rm', '--network', f'container:{container}']
image = 'stalwartlabs/cli:1.0.14'

with tempfile.TemporaryDirectory(prefix='joobjoob-stalwart-init-') as tmp:
    directory = pathlib.Path(tmp)
    os.umask(0o077)
    password = secrets.token_hex(32)
    recovery = directory / 'recovery.env'
    recovery.write_text('STALWART_RECOVERY_ADMIN=admin:' + password + '\n')
    credential = directory / 'cli.env'
    credential.write_text('STALWART_URL=http://127.0.0.1:8080\nSTALWART_USER=admin\nSTALWART_PASSWORD=' + password + '\n')
    overlay = directory / 'recovery.yaml'
    overlay.write_text(f'services:\n  joobjoob-mail:\n    env_file:\n      - {recovery}\n')
    del password
    commands = cli + ['--env-file', str(credential), image]
    try:
        subprocess.run(compose + ['-f', str(overlay)] + up, check=True)
        for _ in range(30):
            if subprocess.run(['docker', 'exec', container, 'curl', '-fsS',
                              'http://127.0.0.1:8080/healthz/ready'],
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0:
                break
            time.sleep(1)
        else:
            raise SystemExit('Stalwart readiness timed out')
        subprocess.run(commands + ['create', 'Certificate',
            '--field', 'certificate={"@type":"File","filePath":"/etc/stalwart/smtp-tls/fullchain.pem"}',
            '--field', 'privateKey={"@type":"File","filePath":"/etc/stalwart/smtp-tls/privkey.pem"}'],
            stdout=subprocess.DEVNULL, check=True)
        subprocess.run(commands + ['create', 'Action/ReloadTlsCertificates'], stdout=subprocess.DEVNULL, check=True)
    finally:
        subprocess.run(compose + up, check=True)
