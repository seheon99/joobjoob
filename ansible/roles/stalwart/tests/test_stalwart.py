"""Run with: python3 -m unittest discover ansible/roles/stalwart/tests"""

import io
import json
import os
import secrets
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

ROLE = Path(__file__).resolve().parents[1]
FILES = ROLE / "files"
sys.path.insert(0, str(FILES))

from production_health import get_objects

# Starts the mail service of compose.yaml on its own volumes and without port 25.
OVERRIDE = """
services:
  joobjoob-mail:
    ports: !override ["127.0.0.1:18888:8080"]
volumes:
  joobjoob-mail-data: !override {}
  joobjoob-mail-etc: !override {}
"""
# The versions production ran before the one in compose.yaml, oldest first.
OLD_VERSIONS = ("v1.2.1", "v1.2.4")
OLD_IMAGE = """
services:
  joobjoob-mail:
    image: stalwartlabs/stalwart:{}
"""


class GetObjectsTest(unittest.TestCase):
    def test_names_the_refused_object_and_the_jmap_error(self):
        response = {"methodResponses": [
            ["x:Asn/get", {"list": []}, "Asn"],
            ["error", {"type": "forbidden", "description": "You are not authorized"}, "Branding"],
        ]}
        environment = {"STALWART_URL": "http://mail.test", "STALWART_USER": "user", "STALWART_PASSWORD": "hidden"}
        with patch.dict(os.environ, environment), \
                patch("urllib.request.urlopen", return_value=io.BytesIO(json.dumps(response).encode())):
            with self.assertRaises(RuntimeError) as raised:
                get_objects(["Asn", "Branding"], ids=["singleton"])
        self.assertEqual(
            str(raised.exception), "Stalwart answered x:Branding/get with error: forbidden: You are not authorized")


class UpgradeTest(unittest.TestCase):
    def test_reads_every_managed_object_from_data_upgraded_through_older_versions(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        directory = Path(temporary.name)
        (directory / "override.yaml").write_text(OVERRIDE)
        (directory / ".api.env").write_text('STALWART_API_KEY=""\n')
        environment = os.environ | dict.fromkeys((
            "JOOBJOOB_WEB_IMAGE_DIGEST", "JOOBJOOB_API_IMAGE_DIGEST", "POSTGRES_DB", "DATABASE_USERNAME",
            "DATABASE_PASSWORD", "STALWART_MAIL_DOMAIN"), "unused") | {
            "STALWART_URL": "http://127.0.0.1:18888",
            "STALWART_USER": "joobjoob-ansible@mail.example.test",
            "STALWART_PASSWORD": secrets.token_urlsafe(32),
        }

        def run(*command):
            result = subprocess.run(command, cwd=directory, env=environment, text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            return result.stdout

        compose = ["docker", "compose", "--project-name", "joobjoob-stalwart-test",
                   "--file", str(ROLE.parents[2] / "compose.yaml"), "--file", "override.yaml"]
        start = ["up", "--detach", "--no-deps", "--wait", "joobjoob-mail"]
        self.addCleanup(run, *compose, "down", "--volumes")
        for version in OLD_VERSIONS:
            (directory / "old.yaml").write_text(OLD_IMAGE.format(version))
            run(*compose, "--file", "old.yaml", *start)
        run(*compose, *start)

        run(sys.executable, "-B", str(FILES / "accounts.py"), *compose)
        objects = (ROLE / "vars/main.yml").read_text().split(">-")[1].split()
        run(sys.executable, "-B", str(FILES / "configure.py"), "inventory", "", "", *objects)
        run(sys.executable, "-B", str(FILES / "production_health.py"), "baseline", *objects)
