"""Signs an APK with the release key from the vault. It prints no secret."""

import argparse
import base64
import os
import subprocess
import tempfile
from dataclasses import dataclass
from pathlib import Path

from maya_creds import CredentialStoreFactory

KEYSTORE_KEY: str = "keystore_base64"
PASSWORD_KEY: str = "keystore_password"
KEY_ALIAS: str = "hovico"
PASSWORD_VARIABLE: str = "APK_KEYSTORE_PASSWORD"


@dataclass(frozen=True)
class Arguments:
    vault: str
    system: str
    apksigner: Path
    temporary: Path
    source: Path
    target: Path


def parse_arguments() -> Arguments:
    parser = argparse.ArgumentParser(description="Signs an APK with the release key from the vault.")
    parser.add_argument("--vault", type=str, required=True, help="the name of the vault")
    parser.add_argument("--system", type=str, required=True, help="the exact name of the system of the release key")
    parser.add_argument("--apksigner", type=Path, required=True, help="the program apksigner")
    parser.add_argument("--temporary", type=Path, required=True, help="the folder for the temporary key file")
    parser.add_argument("source", type=Path, help="the APK")
    parser.add_argument("target", type=Path, help="the signed APK")
    values = parser.parse_args()
    return Arguments(
        vault=values.vault,
        system=values.system,
        apksigner=values.apksigner,
        temporary=values.temporary,
        source=values.source,
        target=values.target,
    )


def sign(arguments: Arguments) -> None:
    store = CredentialStoreFactory.default()
    with store.preload() as preload:
        preload.read(vault=arguments.vault, system=arguments.system, key=KEYSTORE_KEY)
        preload.read(vault=arguments.vault, system=arguments.system, key=PASSWORD_KEY)
    keystore: str = store.get_secret(vault=arguments.vault, system=arguments.system, key=KEYSTORE_KEY)
    password: str = store.get_secret(vault=arguments.vault, system=arguments.system, key=PASSWORD_KEY)
    # apksigner reads the key only from a file. The folder is only for this user, and it is deleted after the use.
    with tempfile.TemporaryDirectory(dir=arguments.temporary) as folder:
        key_file: Path = Path(folder) / "release.p12"
        key_file.write_bytes(data=base64.b64decode(s=keystore))
        subprocess.run(
            args=[
                str(arguments.apksigner), "sign",
                "--ks", str(key_file), "--ks-type", "PKCS12", "--ks-key-alias", KEY_ALIAS,
                "--ks-pass", f"env:{PASSWORD_VARIABLE}",
                "--out", str(arguments.target), str(arguments.source),
            ],
            env={**os.environ, PASSWORD_VARIABLE: password},
            check=True,
        )


if __name__ == "__main__":
    sign(arguments=parse_arguments())
