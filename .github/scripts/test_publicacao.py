import hashlib
import io
import json
import os
import stat
import subprocess
import sys
import tarfile
import tempfile
import unittest
from contextlib import chdir, redirect_stdout
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from zipfile import ZipFile, ZipInfo

import publicacao as p


IMAGEM_ID = "sha256:" + "e" * 64
CAMINHO_EXEMPLO = p.PREFIXO_BIBLIOTECAS + "exemplo-1.0.jar"
PACOTE_EXEMPLO = {
    "Name": "br.test:exemplo", "Version": "1.0", "FilePath": CAMINHO_EXEMPLO,
    "Identifier": {"PURL": "pkg:maven/br.test/exemplo@1.0"},
}
INVENTARIO_EXEMPLO = {"idImagem": IMAGEM_ID, "bibliotecas": {CAMINHO_EXEMPLO: [("br.test", "exemplo", "1.0")]}}
INDICE_EXEMPLO = {
    "referencia": f"{p.REPOSITORIO_INDICE_JAVA}@sha256:{'f' * 64}",
    "digestOCI": "sha256:" + "f" * 64, "atualizadoEm": "2026-12-17T01:02:00Z",
}


def relatorio_java(pacotes=(PACOTE_EXEMPLO,), severidade=None):
    so = {"Class": "os-pkgs"}
    if severidade:
        so["Vulnerabilities"] = [{"Severity": severidade}]
    return {"Metadata": {"ImageID": IMAGEM_ID}, "Results": [
        so, {"Class": "lang-pkgs", "Type": "jar", "Packages": list(pacotes)},
    ]}


def bootjar_exemplo():
    biblioteca = io.BytesIO()
    with ZipFile(biblioteca, "w") as jar:
        jar.writestr("META-INF/maven/br.test/exemplo/pom.properties", "groupId=br.test\nartifactId=exemplo\nversion=1.0\n")
    bootjar = io.BytesIO()
    with ZipFile(bootjar, "w") as jar:
        jar.writestr("BOOT-INF/lib/exemplo-1.0.jar", biblioteca.getvalue())
    return bootjar.getvalue()


def evento(sha="a" * 40):
    return {
        "action": "completed", "repository": {"full_name": p.REPOSITORIO, "id": 300},
        "workflow_run": {
            "id": 42, "run_attempt": 3,
            "status": "completed", "conclusion": "success", "event": "push",
            "head_branch": "main", "head_repository": {"full_name": p.REPOSITORIO, "id": 300},
            "head_sha": sha, "name": "CI", "path": ".github/workflows/ci.yml",
        },
    }


class PublicacaoTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.ambiente = patch.dict(os.environ, {
            "SOURCE_SHA": "a" * 40, "APP": p.APLICACOES[0], "CREATED": "2026-11-18T10:44:57+00:00",
            "GITHUB_REPOSITORY": p.REPOSITORIO, "GITHUB_EVENT_NAME": "workflow_run",
            "GITHUB_OUTPUT": str(Path(self.temp.name) / "output"),
            "GITHUB_EVENT_PATH": str(Path(self.temp.name) / "evento.json"),
            "RUNNER_TEMP": self.temp.name, "SCAN_DIR": self.temp.name,
            "GITHUB_ACTOR": "operador-teste", "GHCR_TOKEN": "credencial-ficticia-de-teste",
            "GITHUB_RUN_ID": "123", "GITHUB_STEP_SUMMARY": str(Path(self.temp.name) / "summary"),
            "ACTIONS_TOKEN": "token-actions-ficticio", "REUTILIZADA": "true",
        })
        self.ambiente.start()
        self.addCleanup(self.ambiente.stop)

    def test_evento_positivo(self):
        self.assertEqual(p.validar_evento(evento(), p.REPOSITORIO), "a" * 40)
        dados = evento()
        dados["workflow_run"]["path"] = ".github/workflows/ci.yml@main"
        self.assertEqual(p.validar_evento(dados, p.REPOSITORIO), "a" * 40)

    def test_origens_negativas(self):
        casos = {
            "conclusion": ["failure", "cancelled", "skipped", None],
            "event": ["pull_request", "pull_request_target", "workflow_dispatch"],
            "head_branch": ["feature", "main; echo injetado"],
            "head_repository": [{"full_name": "invasor/fork"}, None],
            "head_sha": ["a" * 39, "b" * 41, "$(echo injetado)", "A" * 40, "-main", None],
            "status": ["in_progress"], "name": ["Outro CI"],
            "path": [".github/workflows/falso.yml", ".github/workflows/falso.yml@main", ".github/workflows/ci.yml@outra"],
        }
        for campo, valores in casos.items():
            for valor in valores:
                with self.subTest(campo=campo, valor=valor):
                    dados = evento()
                    dados["workflow_run"][campo] = valor
                    with self.assertRaises(ValueError):
                        p.validar_evento(dados, p.REPOSITORIO)
        for repositorio in ("invasor/fork", "lildtz/duplicata-escritural-financiamento"):
            with self.assertRaises(ValueError):
                p.validar_evento(evento(), repositorio)
        dados = evento()
        dados["repository"]["full_name"] = "invasor/fork"
        with self.assertRaises(ValueError):
            p.validar_evento(dados, p.REPOSITORIO)
        dados = evento()
        dados["action"] = "requested"
        with self.assertRaises(ValueError):
            p.validar_evento(dados, p.REPOSITORIO)

    def test_evento_pr_nao_executa_git(self):
        dados = evento()
        dados["workflow_run"]["event"] = "pull_request"
        Path(os.environ["GITHUB_EVENT_PATH"]).write_text(json.dumps(dados), encoding="utf-8")
        with patch.object(p, "executar") as executar:
            with self.assertRaises(ValueError):
                p.autorizar()
            executar.assert_not_called()

    def test_outro_gatilho_nao_executa_git(self):
        with patch.dict(os.environ, {"GITHUB_EVENT_NAME": "push"}), patch.object(p, "executar") as executar:
            with self.assertRaises(ValueError):
                p.autorizar()
            executar.assert_not_called()

    def test_ancestralidade_real_inclui_sha_antigo_e_rejeita_fora_da_main(self):
        def git(*args):
            return subprocess.check_output(("git", *args), text=True, stderr=subprocess.DEVNULL).strip()

        with chdir(self.temp.name):
            git("init", "--initial-branch=main")
            git("-c", "user.name=Teste", "-c", "user.email=teste@example.invalid", "commit", "--allow-empty", "-m", "base")
            base = git("rev-parse", "HEAD")
            git("checkout", "-b", "feature")
            git("-c", "user.name=Teste", "-c", "user.email=teste@example.invalid", "commit", "--allow-empty", "-m", "fora")
            fora = git("rev-parse", "HEAD")
            git("checkout", "main")
            git("-c", "user.name=Teste", "-c", "user.email=teste@example.invalid", "commit", "--allow-empty", "-m", "main-avancou")
            git("update-ref", "refs/remotes/origin/main", git("rev-parse", "HEAD"))
            for sha, permitido in ((base, True), (fora, False), ("b" * 40, False)):
                Path(os.environ["GITHUB_EVENT_PATH"]).write_text(json.dumps(evento(sha)), encoding="utf-8")
                if permitido:
                    p.autorizar()
                    self.assertIn(f"sha={base}", Path(os.environ["GITHUB_OUTPUT"]).read_text(encoding="utf-8"))
                else:
                    with self.assertRaises(subprocess.CalledProcessError):
                        p.autorizar()

    def resposta_manifesto(self, **alteracoes):
        dados = {"mediaType": p.MANIFESTOS[0], "config": {"digest": "sha256:" + "c" * 64}}
        dados.update(alteracoes)
        corpo = json.dumps(dados).encode()
        return corpo, {"Docker-Content-Digest": "sha256:" + hashlib.sha256(corpo).hexdigest()}

    def test_manifesto_verifica_hash_e_destino(self):
        resposta = self.resposta_manifesto()
        with patch.object(p, "obter", side_effect=[(b'{"token":"ficticio"}', {}), resposta]) as obter:
            self.assertEqual(p.manifesto()["digest"], resposta[1]["Docker-Content-Digest"])
            for chamada in obter.call_args_list:
                self.assertTrue(chamada.args[0].startswith("https://ghcr.io/"))

    def test_somente_404_conhecido_significa_ausente(self):
        for codigo in ("MANIFEST_UNKNOWN", "NAME_UNKNOWN"):
            erro = HTTPError("https://ghcr.io/", 404, "ausente", {}, io.BytesIO(json.dumps({"errors": [{"code": codigo}]}).encode()))
            with patch.object(p, "obter", side_effect=[(b'{"token":"ficticio"}', {}), erro]):
                self.assertIsNone(p.manifesto())
        for status in (401, 403, 404, 429, 500):
            erro = HTTPError("https://ghcr.io/", status, "falha", {}, io.BytesIO(b'{"errors":[{"code":"DENIED"}]}'))
            with patch.object(p, "obter", side_effect=[(b'{"token":"ficticio"}', {}), erro]):
                with self.assertRaises(ValueError):
                    p.manifesto()

    def test_timeout_nao_significa_ausente(self):
        with patch.object(p, "obter", side_effect=TimeoutError):
            with self.assertRaises(TimeoutError):
                p.manifesto()

    def test_digest_corrompido_e_index_bloqueados(self):
        corpo, headers = self.resposta_manifesto()
        respostas = [(corpo + b" ", headers), self.resposta_manifesto(mediaType="application/vnd.oci.image.index.v1+json")]
        for resposta in respostas:
            with patch.object(p, "obter", side_effect=[(b'{"token":"ficticio"}', {}), resposta]):
                with self.assertRaises(ValueError):
                    p.manifesto()

    def test_redirecionamento_nao_encaminha_credencial(self):
        self.assertIsNone(p.SemRedirecionamento().redirect_request(None, None, 302, "", {}, "https://outro.invalid"))

    def imagem(self):
        return {"Os": "linux", "Architecture": "amd64", "Config": {"User": "10001:10001", "Labels": {
            "org.opencontainers.image.source": p.FONTE,
            "org.opencontainers.image.revision": os.environ["SOURCE_SHA"],
            "org.opencontainers.image.created": os.environ["CREATED"],
        }}}

    def test_imagem_plataforma_usuario_e_labels(self):
        with patch.object(p, "executar", return_value=json.dumps([self.imagem()])):
            p.validar_imagem("imagem-ficticia")
        for campo, valor in (("Os", "windows"), ("Architecture", "arm64"), ("User", "0"), ("revision", "b" * 40), ("source", "https://outro.invalid"), ("created", "outra")):
            dados = self.imagem()
            if campo in ("Os", "Architecture"):
                dados[campo] = valor
            elif campo == "User":
                dados["Config"][campo] = valor
            else:
                dados["Config"]["Labels"]["org.opencontainers.image." + campo] = valor
            with patch.object(p, "executar", return_value=json.dumps([dados])):
                with self.assertRaises(ValueError):
                    p.validar_imagem("imagem-ficticia")

    def test_tag_existente_reutilizada_sem_push(self):
        with patch.object(p, "manifesto", return_value={"digest": "sha256:" + "d" * 64}), patch.object(p, "executar") as executar, patch.object(p, "validar_imagem"):
            p.consultar()
            self.assertEqual([c.args[:2] for c in executar.call_args_list], [("docker", "pull"), ("docker", "tag")])
            self.assertIn("digest=sha256:", Path(os.environ["GITHUB_OUTPUT"]).read_text(encoding="utf-8"))

    def test_tag_ausente_nao_executa_docker(self):
        with patch.object(p, "manifesto", return_value=None), patch.object(p, "executar") as executar:
            p.consultar()
            executar.assert_not_called()

    def test_tag_incompativel_nao_e_reutilizada(self):
        with patch.object(p, "manifesto", return_value={"digest": "sha256:" + "d" * 64}), patch.object(p, "executar") as executar, patch.object(p, "validar_imagem", side_effect=ValueError):
            with self.assertRaises(ValueError):
                p.consultar()
            self.assertEqual(executar.call_count, 1)

    def test_recupera_push_aceito_com_resposta_perdida_sem_republicar(self):
        with tarfile.open(Path(self.temp.name, "imagem.tar"), "w") as arquivo:
            for nome, dados in (("manifest.json", b'[{"Config":"config.json"}]'), ("config.json", b"{}")):
                info = tarfile.TarInfo(nome)
                info.size = len(dados)
                arquivo.addfile(info, io.BytesIO(dados))
        with patch.object(p, "manifesto", side_effect=[None, TimeoutError]), patch.object(p, "executar") as executar:
            with self.assertRaises(TimeoutError):
                p.publicar()
            self.assertEqual(executar.call_args.args[:2], ("docker", "push"))
        with patch.object(p, "manifesto", return_value={"digest": "sha256:" + "d" * 64}), patch.object(p, "executar") as executar, patch.object(p, "validar_imagem"):
            p.consultar()
            self.assertNotIn(("docker", "push"), [c.args[:2] for c in executar.call_args_list])

    def test_identidade_rejeita_aplicacao_e_sha_injetados(self):
        imagem, tag = p.identidade()
        self.assertEqual(imagem, "ghcr.io/lildtz/" + p.APLICACOES[0])
        self.assertEqual(tag, "sha-" + "a" * 40)
        for ambiente in ({"APP": "../outra"}, {"APP": "$(echo injetado)"}, {"SOURCE_SHA": "a" * 40 + "\n"}):
            with patch.dict(os.environ, ambiente), self.assertRaises(ValueError):
                p.identidade()

    def test_corrida_nao_sobrescreve(self):
        with patch.object(p, "manifesto", return_value={"digest": "ja-existe"}), patch.object(p, "executar") as executar:
            with self.assertRaises(ValueError):
                p.publicar()
            executar.assert_not_called()

    def test_publicacao_confere_config_e_registra_digest(self):
        config_bytes = b'{"config":"ficticia"}'
        esperado = "sha256:" + hashlib.sha256(config_bytes).hexdigest()
        with tarfile.open(Path(self.temp.name, "imagem.tar"), "w") as arquivo:
            for nome, dados in (("manifest.json", b'[{"Config":"config.json"}]'), ("config.json", config_bytes)):
                info = tarfile.TarInfo(nome)
                info.size = len(dados)
                arquivo.addfile(info, io.BytesIO(dados))
        for config, valido in ((esperado, True), ("divergente", False)):
            with patch.object(p, "manifesto", side_effect=[None, {"config": config, "digest": "sha256:" + "d" * 64}]), patch.object(p, "executar") as executar:
                if valido:
                    p.publicar()
                else:
                    with self.assertRaises(ValueError):
                        p.publicar()
                self.assertEqual(executar.call_args.args[:2], ("docker", "push"))

    def test_rejeita_archive_sem_config_regular_ou_com_blob_divergente(self):
        caminho = Path(self.temp.name, "imagem.tar")
        nome_config = "blobs/sha256/" + "b" * 64
        for tipo in (None, tarfile.SYMTYPE, tarfile.REGTYPE):
            with self.subTest(tipo=tipo), tarfile.open(caminho, "w") as arquivo:
                dados = json.dumps([{"Config": nome_config}]).encode()
                entrada = tarfile.TarInfo("manifest.json")
                entrada.size = len(dados)
                arquivo.addfile(entrada, io.BytesIO(dados))
                if tipo is not None:
                    config = tarfile.TarInfo(nome_config)
                    config.type = tipo
                    config.size = 2 if tipo == tarfile.REGTYPE else 0
                    arquivo.addfile(config, io.BytesIO(b"{}"))
            with self.assertRaises(ValueError):
                p.digest_configuracao(caminho)

    def test_critica_bloqueia_mesmo_sem_correcao_e_high_e_reportada(self):
        for severidade in ("HIGH", "CRITICAL"):
            relatorio = relatorio_java(severidade=severidade)
            with redirect_stdout(io.StringIO()):
                if severidade == "HIGH":
                    p.avaliar_vulnerabilidades(relatorio, INVENTARIO_EXEMPLO, p.APLICACOES[0])
                else:
                    with self.assertRaisesRegex(ValueError, "CRITICAL"):
                        p.avaliar_vulnerabilidades(relatorio, INVENTARIO_EXEMPLO, p.APLICACOES[0])
        with self.assertRaises(ValueError):
            p.avaliar_vulnerabilidades({"Results": [{"Class": "os-pkgs"}]}, INVENTARIO_EXEMPLO, p.APLICACOES[0])

    def test_relatorio_sem_java_ou_inventario_vazio_e_rejeitado(self):
        for resultado in (
            {"Class": "lang-pkgs", "Type": "npm", "Packages": [{"Name": "pacote-node"}]},
            {"Class": "lang-pkgs", "Type": "jar", "Packages": []},
            {"Class": "lang-pkgs", "Type": "jar"},
        ):
            with self.subTest(resultado=resultado), self.assertRaises(ValueError):
                p.avaliar_vulnerabilidades({"Results": [{"Class": "os-pkgs"}, resultado]}, INVENTARIO_EXEMPLO, p.APLICACOES[0])
        with self.assertRaises(ValueError):
            p.avaliar_vulnerabilidades({}, INVENTARIO_EXEMPLO, p.APLICACOES[0])

    def test_relatorio_com_inventario_java_sem_cves_e_aceito(self):
        with redirect_stdout(io.StringIO()):
            p.avaliar_vulnerabilidades(relatorio_java(), INVENTARIO_EXEMPLO, p.APLICACOES[0])

    def test_inventario_nao_vazio_com_jars_omitidos_falha(self):
        outro_caminho = p.PREFIXO_BIBLIOTECAS + "spring-boot-4.1.4.jar"
        inventario = {**INVENTARIO_EXEMPLO, "bibliotecas": {CAMINHO_EXEMPLO: [], outro_caminho: []}}
        with self.assertRaisesRegex(ValueError, "Inventário Java incompleto: spring-boot-4.1.4.jar"):
            p.avaliar_vulnerabilidades(relatorio_java(), inventario, p.APLICACOES[0])

    def test_rejeita_identidade_caminho_versao_e_purl_divergentes(self):
        for alteracao in (
            {"Name": "outro.grupo:exemplo", "Identifier": {}},
            {"Name": "br.test:outro", "Identifier": {}},
            {"FilePath": p.PREFIXO_BIBLIOTECAS + "outro-1.0.jar"},
            {"Version": "2.0", "Identifier": {}},
            {"Identifier": {"PURL": "pkg:maven/outro.grupo/exemplo@1.0"}},
        ):
            with self.subTest(alteracao=alteracao), self.assertRaises(ValueError):
                p.avaliar_vulnerabilidades(relatorio_java([{**PACOTE_EXEMPLO, **alteracao}]), INVENTARIO_EXEMPLO, p.APLICACOES[0])
        duplicado = relatorio_java([PACOTE_EXEMPLO, PACOTE_EXEMPLO])
        with self.assertRaisesRegex(ValueError, "duplicado"):
            p.avaliar_vulnerabilidades(duplicado, INVENTARIO_EXEMPLO, p.APLICACOES[0])
        with self.assertRaisesRegex(ValueError, "imagem analisada diverge"):
            p.avaliar_vulnerabilidades(relatorio_java(), {**INVENTARIO_EXEMPLO, "idImagem": "sha256:" + "0" * 64}, p.APLICACOES[0])
        inventario = {**INVENTARIO_EXEMPLO, "bibliotecas": {CAMINHO_EXEMPLO: [("br.test", "exemplo", "2.0")]}}
        with self.assertRaisesRegex(ValueError, "Identidade ou versão divergente"):
            p.avaliar_vulnerabilidades(relatorio_java(), inventario, p.APLICACOES[0])

    def test_reconcilia_pacote_principal_e_componentes_embutidos_no_mesmo_jar(self):
        jcip = {**PACOTE_EXEMPLO, "Name": "br.test:jcip", "Version": "1.0-1",
                "Identifier": {"PURL": "pkg:maven/br.test/jcip@1.0-1"}}
        gson = {**PACOTE_EXEMPLO, "Name": "br.test:gson", "Version": "2.13.1",
                "Identifier": {"PURL": "pkg:maven/br.test/gson@2.13.1"}}
        inventario = {**INVENTARIO_EXEMPLO, "bibliotecas": {CAMINHO_EXEMPLO: [
            ("br.test", "exemplo", "1.0"), ("br.test", "jcip", "1.0-1"), ("br.test", "gson", "2.13.1"),
        ]}}
        pacotes = [jcip, gson, PACOTE_EXEMPLO]
        p.avaliar_vulnerabilidades(relatorio_java(pacotes), inventario, p.APLICACOES[0])
        for descricao, entradas, erro in (
            ("sem principal", [jcip, gson], "Inventário Java incompleto"),
            ("duplicata embutida", [*pacotes, jcip], "pacote duplicado"),
            ("versão embutida sem prova", [*pacotes, {**jcip, "Version": "2.0", "Identifier": {}}], "Identidade ou versão divergente"),
            ("PURL embutido divergente", [{**jcip, "Identifier": gson["Identifier"]}, gson, PACOTE_EXEMPLO], "Identidade ou versão divergente"),
        ):
            with self.subTest(descricao=descricao), self.assertRaisesRegex(ValueError, erro):
                p.avaliar_vulnerabilidades(relatorio_java(entradas), inventario, p.APLICACOES[0])
        relatorio = relatorio_java(pacotes)
        relatorio["Results"][1]["Vulnerabilities"] = [{"Severity": "CRITICAL", "PkgName": jcip["Name"]}]
        with self.assertRaisesRegex(ValueError, "CRITICAL"):
            p.avaliar_vulnerabilidades(relatorio, inventario, p.APLICACOES[0])

    def test_rejeita_dois_pacotes_principais_para_o_mesmo_jar(self):
        caminho = p.PREFIXO_BIBLIOTECAS + "exemplo-extra-1.0.jar"
        pacotes = [
            {"FilePath": caminho, "Name": "br.test:exemplo-extra", "Version": "1.0"},
            {"FilePath": caminho, "Name": "br.test:exemplo", "Version": "extra-1.0"},
        ]
        with self.assertRaisesRegex(ValueError, "mais de um pacote principal"):
            p.reconciliar_bibliotecas({caminho: []}, pacotes, p.APLICACOES[0])

    def test_excecao_exata_da_biblioteca_interna_e_exclusiva_da_signataria(self):
        internos = {**INVENTARIO_EXEMPLO, "bibliotecas": {CAMINHO_EXEMPLO: [], p.BIBLIOTECA_INTERNA: []}}
        for app in p.APLICACOES_SIGNATARIA:
            p.avaliar_vulnerabilidades(relatorio_java(), internos, app)
        with self.assertRaisesRegex(ValueError, "incompleto"):
            p.avaliar_vulnerabilidades(relatorio_java(), internos, p.APLICACOES[0])
        outro = p.BIBLIOTECA_INTERNA.replace(".jar", "-externo.jar")
        with self.assertRaisesRegex(ValueError, "incompleto"):
            p.avaliar_vulnerabilidades(relatorio_java(), {**internos, "bibliotecas": {CAMINHO_EXEMPLO: [], outro: []}}, p.APLICACOES[1])

    def test_fixa_digest_verificado_do_manifesto_do_indice_java(self):
        manifesto = json.dumps({"mediaType": p.MANIFESTOS[0], "layers": [
            {"mediaType": "application/vnd.aquasec.trivy.javadb.layer.v1.tar+gzip"},
        ]}).encode()
        digest = "sha256:" + hashlib.sha256(manifesto).hexdigest()
        with patch.object(p, "obter", return_value=(manifesto, {"Docker-Content-Digest": digest})):
            p.fixar_indice_java()
        self.assertEqual(Path(os.environ["GITHUB_OUTPUT"]).read_text(encoding="utf-8"),
                         f"referencia={p.REPOSITORIO_INDICE_JAVA}@{digest}\n")
        with patch.object(p, "obter", return_value=(manifesto, {"Docker-Content-Digest": INDICE_EXEMPLO["digestOCI"]})):
            with self.assertRaisesRegex(ValueError, "digest inválido"):
                p.fixar_indice_java()

    def test_registra_o_digest_fixado_e_a_data_lida_do_cache(self):
        caminho = Path(self.temp.name) / "trivy-cache/java-db/metadata.json"
        caminho.parent.mkdir(parents=True)
        caminho.write_text(json.dumps({"Version": 1, "UpdatedAt": INDICE_EXEMPLO["atualizadoEm"]}), encoding="utf-8")
        with patch.dict(os.environ, {"JAVA_DB_REFERENCIA": INDICE_EXEMPLO["referencia"]}):
            p.registrar_indice_java()
        self.assertEqual(json.loads(p.arquivo_indice_java().read_text(encoding="utf-8")), INDICE_EXEMPLO)
        with patch.dict(os.environ, {"JAVA_DB_REFERENCIA": p.REPOSITORIO_INDICE_JAVA + ":1"}):
            with self.assertRaisesRegex(ValueError, "Referência inválida"):
                p.registrar_indice_java()

    def test_relatorio_ausente_ou_invalido_falha_sem_publicar(self):
        script = str(Path(p.__file__).resolve())
        ambiente = dict(os.environ, PYTHONIOENCODING="utf-8", JAVA_DB_REFERENCIA=INDICE_EXEMPLO["referencia"])
        metadados = Path(self.temp.name) / "trivy-cache/java-db/metadata.json"
        metadados.parent.mkdir(parents=True)
        metadados.write_text(json.dumps({"Version": 1, "UpdatedAt": INDICE_EXEMPLO["atualizadoEm"]}), encoding="utf-8")
        resultado = subprocess.run((sys.executable, "-B", script, "vulnerabilidades"), env=ambiente, text=True, capture_output=True)
        self.assertEqual(resultado.returncode, 1)
        self.assertIn("FileNotFoundError", resultado.stderr)
        Path(self.temp.name, p.APLICACOES[0] + "-vulnerabilidades.json").write_text("{incompleto", encoding="utf-8")
        resultado = subprocess.run((sys.executable, "-B", script, "vulnerabilidades"), env=ambiente, text=True, capture_output=True)
        self.assertEqual(resultado.returncode, 1)
        self.assertIn("JSONDecodeError", resultado.stderr)

    def test_rastreabilidade_confere_digest_remoto(self):
        digest = "sha256:" + "d" * 64
        p.arquivo_indice_java().write_text(json.dumps(INDICE_EXEMPLO), encoding="utf-8")
        with patch.dict(os.environ, {"DIGEST": digest}), patch.object(p, "manifesto", return_value={"digest": digest}):
            p.registrar()
            registro = json.loads(Path(self.temp.name, p.APLICACOES[0] + "-publicacao.json").read_text(encoding="utf-8"))
            self.assertEqual(registro["digestOCI"], digest)
            self.assertEqual(registro["plataforma"], "linux/amd64")
            self.assertEqual(registro["workflow"], p.FONTE + "/actions/runs/123")
            self.assertTrue(registro["reutilizada"])
            self.assertNotIn("bootjarCi", registro)
            self.assertEqual(registro["indiceJava"], INDICE_EXEMPLO)
        with patch.dict(os.environ, {"DIGEST": digest}), patch.object(p, "manifesto", return_value={"digest": "alterado"}):
            with self.assertRaises(ValueError):
                p.registrar()


class ArtefatosCiTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.pasta = Path(temp.name)
        self.evento = evento()
        self.run = {**self.evento["workflow_run"], "repository": self.evento["repository"]}
        self.check = {
            "name": "Build e testes", "status": "completed", "conclusion": "success",
            "run_id": 42, "head_sha": "a" * 40,
        }
        self.app = p.APLICACOES[0]
        self.origem = {
            "repositorio": p.REPOSITORIO, "shaGit": "a" * 40, "execucaoCi": 42,
            "tentativaCi": 3, "aplicacao": self.app, "digestJdk": "sha256:" + "b" * 64,
        }
        self.jar = bootjar_exemplo()
        self.hash_jar = hashlib.sha256(self.jar).hexdigest()
        self.artefato = {
            "id": 71, "expired": False, "digest": "sha256:" + "c" * 64,
            "name": f"bootjar-{self.app}-{'a' * 40}-42-3",
            "workflow_run": {"id": 42, "head_sha": "a" * 40, "head_branch": "main",
                             "repository_id": 300, "head_repository_id": 300},
        }
        caminho = self.pasta / "evento.json"
        caminho.write_text(json.dumps(self.evento), encoding="utf-8")
        ambiente = patch.dict(os.environ, {
            "APP": self.app, "SOURCE_SHA": "a" * 40, "CREATED": "2026-12-15T10:00:00+00:00",
            "GITHUB_EVENT_NAME": "workflow_run", "GITHUB_REPOSITORY": p.REPOSITORIO,
            "GITHUB_EVENT_PATH": str(caminho), "RUNNER_TEMP": str(self.pasta), "SCAN_DIR": str(self.pasta),
            "ACTIONS_TOKEN": "token-actions-ficticio", "REUTILIZADA": "false",
            "DIGEST": "sha256:" + "d" * 64, "GITHUB_RUN_ID": "123",
            "GITHUB_STEP_SUMMARY": str(self.pasta / "summary"),
        })
        ambiente.start()
        self.addCleanup(ambiente.stop)

    def zip(self, **alteracoes):
        origem = {**self.origem, "sha256Jar": self.hash_jar}
        entradas = {"app.jar": self.jar, "origem.json": json.dumps(origem)}
        entradas.update(alteracoes)
        dados = io.BytesIO()
        with ZipFile(dados, "w") as arquivo:
            for nome, corpo in entradas.items():
                arquivo.writestr(nome, corpo)
        return dados.getvalue()

    def test_ci_confirma_a_tentativa_exata_e_o_check_obrigatorio(self):
        for run, check, valido in (
            (self.run, self.check, True),
            ({**self.run, "path": ".github/workflows/ci.yml@main"}, self.check, True),
            (self.run, {**self.check, "run_attempt": 3}, True),
            ({**self.run, "path": ".github/workflows/ci.yml@outra"}, self.check, False),
            ({**self.run, "run_attempt": 2}, self.check, False),
            ({**self.run, "head_sha": "c" * 40}, self.check, False),
            ({**self.run, "event": "pull_request"}, self.check, False),
            ({**self.run, "event": "workflow_dispatch"}, self.check, False),
            ({**self.run, "head_repository": {"full_name": "terceiro/fork", "id": 7}}, self.check, False),
            (self.run, {**self.check, "run_attempt": 2}, False),
            (self.run, {**self.check, "run_id": 43}, False),
            (self.run, {**self.check, "head_sha": "c" * 40}, False),
            (self.run, {**self.check, "conclusion": "failure"}, False),
        ):
            with self.subTest(run=run, check=check), patch.object(p, "consultar_actions", side_effect=[
                json.dumps(run), json.dumps({"total_count": 1, "jobs": [check]}),
            ]) as api:
                if valido:
                    p.validar_ci()
                    self.assertEqual([c.args[0] for c in api.call_args_list],
                                     ["runs/42/attempts/3", "runs/42/attempts/3/jobs?per_page=100"])
                else:
                    with self.assertRaises(ValueError):
                        p.validar_ci()

    def test_selecao_exige_um_artefato_da_aplicacao_e_tentativa(self):
        for itens, valido in (
            ([self.artefato], True), ([], False), ([self.artefato, self.artefato], False),
            ([{**self.artefato, "expired": True}], False),
            ([{**self.artefato, "name": self.artefato["name"][:-1] + "2"}], False),
            ([{**self.artefato, "name": self.artefato["name"].replace(self.app, p.APLICACOES[1])}], False),
            ([{**self.artefato, "workflow_run": {**self.artefato["workflow_run"], "head_sha": "c" * 40}}], False),
            ([{**self.artefato, "digest": None}], False),
        ):
            dados = {"total_count": len(itens), "artifacts": itens}
            with self.subTest(itens=itens), patch.object(p, "consultar_actions", return_value=json.dumps(dados)) as api:
                if valido:
                    self.assertEqual(p.selecionar_artefato(42, 3, 300, "a" * 40, self.app), self.artefato)
                    api.assert_called_once_with("runs/42/artifacts?name=" + self.artefato["name"])
                else:
                    with self.assertRaises(ValueError):
                        p.selecionar_artefato(42, 3, 300, "a" * 40, self.app)

    def test_download_confere_zip_e_nao_encaminha_token(self):
        dados = self.zip()
        artefato = {**self.artefato, "digest": "sha256:" + hashlib.sha256(dados).hexdigest()}
        destino = "https://artefatos.example.invalid/zip"
        for resposta, corpo, valido in (
            ((302, destino), dados, True), ((302, destino), b"zip alterado", False),
            ((302, "http://artefatos.example.invalid/zip"), dados, False), ((410, ""), dados, False),
        ):
            erro = HTTPError(p.API_ACTIONS, resposta[0], "teste", {"Location": resposta[1]}, io.BytesIO())
            with self.subTest(resposta=resposta, valido=valido), patch.object(
                p, "obter", side_effect=[erro, (corpo, {})]
            ) as obter:
                if valido:
                    self.assertEqual(p.baixar_artefato(artefato), dados)
                else:
                    with self.assertRaises(ValueError):
                        p.baixar_artefato(artefato)
                self.assertEqual(obter.call_args_list[0].args[1]["Authorization"], "Bearer token-actions-ficticio")
                if resposta == (302, destino):
                    self.assertEqual(obter.call_args_list[1].args, (destino, {}))
                else:
                    self.assertEqual(obter.call_count, 1)

        redireciona = HTTPError(p.API_ACTIONS, 302, "teste", {"Location": destino}, io.BytesIO())
        indisponivel = HTTPError(destino + "?assinatura=ficticia", 503, "teste", {}, io.BytesIO())
        with patch.object(p, "obter", side_effect=[redireciona, indisponivel]):
            with self.assertRaisesRegex(ValueError, r"ZIP da CI indisponível \(HTTP 503\)") as erro:
                p.baixar_artefato(artefato)
            self.assertNotIn("assinatura", str(erro.exception))

    def test_rejeita_troca_de_origem_jar_e_entradas_inesperadas(self):
        contexto = self.pasta / "contexto"
        for alteracao in (
            {"shaGit": "c" * 40}, {"tentativaCi": 2}, {"aplicacao": p.APLICACOES[1]},
            {"digestJdk": "sha256:" + "d" * 64}, {"execucaoCi": 41},
        ):
            origem = {**self.origem, "sha256Jar": self.hash_jar, **alteracao}
            with self.subTest(alteracao=alteracao), self.assertRaises(ValueError):
                p.extrair_jar(self.zip(**{"origem.json": json.dumps(origem)}), contexto, self.origem)
        for alteracao in ({"app.jar": b"outro"}, {"../outro": b"extra"}, {"gradlew": b"extra"}):
            with self.subTest(alteracao=alteracao), self.assertRaises(ValueError):
                p.extrair_jar(self.zip(**alteracao), contexto, self.origem)
        link = ZipInfo("app.jar")
        link.create_system = 3
        link.external_attr = stat.S_IFLNK << 16
        dados = io.BytesIO()
        with ZipFile(dados, "w") as arquivo:
            arquivo.writestr(link, self.jar)
            arquivo.writestr("origem.json", json.dumps({**self.origem, "sha256Jar": self.hash_jar}))
        with self.assertRaises(ValueError):
            p.extrair_jar(dados.getvalue(), contexto, self.origem)
        self.assertFalse(contexto.exists())
        self.assertEqual(p.extrair_jar(self.zip(), contexto, self.origem), self.hash_jar)
        self.assertEqual([item.name for item in contexto.iterdir()], ["app.jar"])

    def test_coleta_e_registro_vinculam_o_artefato_a_nova_imagem(self):
        dockerfile = self.pasta / self.app / "Dockerfile"
        dockerfile.parent.mkdir()
        dockerfile.write_text(f"FROM temurin@{self.origem['digestJdk']} AS build\n", encoding="utf-8")
        with chdir(self.pasta), patch.object(p, "selecionar_artefato", return_value=self.artefato), patch.object(
            p, "baixar_artefato", return_value=self.zip()
        ):
            p.preparar_artefato()
        digest = "sha256:" + "d" * 64
        p.arquivo_indice_java().write_text(json.dumps(INDICE_EXEMPLO), encoding="utf-8")
        with patch.object(p, "manifesto", return_value={"digest": digest}):
            p.registrar()
        registro = json.loads((self.pasta / f"{self.app}-publicacao.json").read_text(encoding="utf-8"))
        self.assertFalse(registro["reutilizada"])
        self.assertEqual(registro["bootjarCi"], {
            **self.origem, "sha256Jar": self.hash_jar, "artefatoCi": 71,
            "digestArtefato": self.artefato["digest"],
        })

    def test_jar_empacotado_deve_ter_o_hash_do_artefato(self):
        (self.pasta / "origem-bootjar.json").write_text(json.dumps({"sha256Jar": self.hash_jar}), encoding="utf-8")
        archive = self.pasta / "imagem.tar"
        config = b'{"architecture":"amd64","os":"linux"}'
        hash_config = hashlib.sha256(config).hexdigest()
        nome_config = f"blobs/sha256/{hash_config}"
        with tarfile.open(archive, "w") as arquivo:
            for nome, dados in (("manifest.json", json.dumps([{"Config": nome_config}]).encode()), (nome_config, config)):
                entrada = tarfile.TarInfo(nome)
                entrada.size = len(dados)
                arquivo.addfile(entrada, io.BytesIO(dados))
        esperado = {"idImagem": f"sha256:{hash_config}", "bibliotecas": {CAMINHO_EXEMPLO: [["br.test", "exemplo", "1.0"]]}}

        def copiar(corpo):
            def escrever_tar(_, *, stdout, check):
                with tarfile.open(fileobj=stdout, mode="w") as arquivo:
                    entrada = tarfile.TarInfo("app.jar")
                    entrada.size = len(corpo)
                    arquivo.addfile(entrada, io.BytesIO(corpo))
            return escrever_tar
        for corpo in (self.jar, b"jar incorreto"):
            with self.subTest(arquivo_correto=(corpo == self.jar)), patch.object(p, "executar", side_effect=[IMAGEM_ID, "container", "", ""]) as executar, patch.object(
                p.subprocess, "run", side_effect=copiar(corpo)
            ):
                if corpo == self.jar:
                    p.validar_jar_empacotado()
                    inventario = json.loads((self.pasta / "bibliotecas-java.json").read_text(encoding="utf-8"))
                    self.assertEqual(inventario, esperado)
                    self.assertEqual(executar.call_args_list[1].args, ("docker", "create", IMAGEM_ID))
                    self.assertEqual(executar.call_args.args, ("docker", "image", "save", "--output", str(archive), IMAGEM_ID))
                    relatorio = {**relatorio_java(), "Metadata": {"ImageID": esperado["idImagem"]}}
                    p.avaliar_vulnerabilidades(relatorio, inventario, self.app)
                else:
                    with self.assertRaises(ValueError):
                        p.validar_jar_empacotado()
                    self.assertEqual(executar.call_count, 3)
        (self.pasta / "origem-bootjar.json").unlink()
        with patch.dict(os.environ, {"REUTILIZADA": "true"}), patch.object(
            p, "executar", side_effect=[IMAGEM_ID, "container", "", ""]
        ), patch.object(p.subprocess, "run", side_effect=copiar(self.jar)):
            p.validar_jar_empacotado()
        inventario = json.loads((self.pasta / "bibliotecas-java.json").read_text(encoding="utf-8"))
        self.assertEqual(inventario, esperado)


if __name__ == "__main__":
    unittest.main()
