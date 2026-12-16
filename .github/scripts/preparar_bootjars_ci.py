"""Prepara os bootJARs e seus manifestos para arquivamento na CI."""

import hashlib
import json
import os
import shutil
from pathlib import Path

APLICACOES = (
    "duplicata-escritural-financiamento-api",
    "duplicata-escritural-signataria-api",
    "duplicata-escritural-signataria-worker",
)


def preparar():
    origem = {
        "repositorio": os.environ["GITHUB_REPOSITORY"],
        "shaGit": os.environ["GITHUB_SHA"],
        "execucaoCi": int(os.environ["GITHUB_RUN_ID"]),
        "tentativaCi": int(os.environ["GITHUB_RUN_ATTEMPT"]),
        "digestJdk": os.environ["DIGEST_JDK"],
    }
    raiz = Path(os.environ["RUNNER_TEMP"]) / "bootjars-ci"
    for aplicacao in APLICACOES:
        destino = raiz / aplicacao
        destino.mkdir(parents=True)
        jar = destino / "app.jar"
        shutil.copyfile(Path(aplicacao) / "build" / "bootjar-ci" / "app.jar", jar)
        with jar.open("rb") as arquivo:
            sha256 = hashlib.file_digest(arquivo, "sha256").hexdigest()
        manifesto = {**origem, "aplicacao": aplicacao, "sha256Jar": sha256}
        (destino / "origem.json").write_text(
            json.dumps(manifesto, indent=2) + "\n", encoding="utf-8"
        )


if __name__ == "__main__":
    preparar()
