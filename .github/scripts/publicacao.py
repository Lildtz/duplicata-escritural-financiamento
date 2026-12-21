"""Guardas da publicação GHCR; somente biblioteca padrão e CLI Docker/Git."""

import base64
import hashlib
import io
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tarfile
import tempfile
from collections import Counter
from datetime import datetime
from http.client import HTTPException
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import parse_qs, unquote, urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener
from zipfile import BadZipFile, ZipFile

REPOSITORIO = "Lildtz/duplicata-escritural-financiamento"
FONTE = f"https://github.com/{REPOSITORIO}"
API_ACTIONS = f"https://api.github.com/repos/{REPOSITORIO}/actions"
APLICACOES_SIGNATARIA = (
    "duplicata-escritural-signataria-api",
    "duplicata-escritural-signataria-worker",
)
APLICACOES = ("duplicata-escritural-financiamento-api", *APLICACOES_SIGNATARIA)
MANIFESTOS = ("application/vnd.oci.image.manifest.v1+json", "application/vnd.docker.distribution.manifest.v2+json")
REPOSITORIO_INDICE_JAVA = "mirror.gcr.io/aquasec/trivy-java-db"
PREFIXO_BIBLIOTECAS = "app/app.jar/BOOT-INF/lib/"
BIBLIOTECA_INTERNA = PREFIXO_BIBLIOTECAS + "duplicata-escritural-signataria-processamento.jar"


def executar(*argumentos, capturar=False):
    return subprocess.run(argumentos, check=True, text=True, capture_output=capturar).stdout


def saida(nome, valor):
    with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as arquivo:
        arquivo.write(f"{nome}={valor}\n")


def validar_evento(evento, repositorio):
    run = evento.get("workflow_run") or {}
    if not (
        repositorio == REPOSITORIO
        and (evento.get("repository") or {}).get("full_name") == REPOSITORIO
        and evento.get("action") == "completed"
        and run.get("status") == "completed"
        and run.get("conclusion") == "success"
        and run.get("event") == "push"
        and run.get("head_branch") == "main"
        and (run.get("head_repository") or {}).get("full_name") == REPOSITORIO
        and run.get("name") == "CI"
        and run.get("path") in (".github/workflows/ci.yml", ".github/workflows/ci.yml@main")
        and isinstance(run.get("head_sha"), str)
        and re.fullmatch(r"[0-9a-f]{40}", run.get("head_sha", ""))
    ):
        raise ValueError("Origem do CI não autorizada")
    return run["head_sha"]


def evento_workflow():
    if os.environ.get("GITHUB_EVENT_NAME") != "workflow_run":
        raise ValueError("Gatilho não autorizado")
    evento = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
    validar_evento(evento, os.environ["GITHUB_REPOSITORY"])
    return evento


def autorizar():
    sha = evento_workflow()["workflow_run"]["head_sha"]
    executar("git", "merge-base", "--is-ancestor", sha, "refs/remotes/origin/main")
    criado = executar("git", "show", "-s", "--format=%cI", sha, capturar=True).strip()
    saida("sha", sha)
    saida("created", criado)


def identidade():
    sha = os.environ["SOURCE_SHA"]
    app = os.environ["APP"]
    criado = os.environ["CREATED"]
    if app not in APLICACOES or not re.fullmatch(r"[0-9a-f]{40}", sha):
        raise ValueError("Aplicação ou SHA inválido")
    if datetime.fromisoformat(criado).tzinfo is None:
        raise ValueError("Data OCI exige timezone")
    return f"ghcr.io/lildtz/{app}", f"sha-{sha}"


class SemRedirecionamento(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None  # Não encaminhar Authorization a outro destino.


def obter(url, headers):
    with build_opener(SemRedirecionamento()).open(Request(url, headers=headers), timeout=30) as resposta:
        return resposta.read(), resposta.headers


def consultar_actions(caminho):
    return obter(f"{API_ACTIONS}/{caminho}", {
        "Accept": "application/vnd.github+json",
        "Authorization": f"Bearer {os.environ['ACTIONS_TOKEN']}",
    })[0]


def referencia_ci():
    evento = evento_workflow()
    run = evento["workflow_run"]
    execucao, tentativa, repositorio = run["id"], run["run_attempt"], evento["repository"]["id"]
    if any(type(valor) is not int or valor <= 0 for valor in (execucao, tentativa, repositorio)):
        raise ValueError("Identificadores da execução, tentativa ou repositório inválidos")
    return execucao, tentativa, repositorio, run["head_sha"]


def validar_ci():
    execucao, tentativa, repositorio, sha = referencia_ci()
    caminho = f"runs/{execucao}/attempts/{tentativa}"
    run = json.loads(consultar_actions(caminho))
    if (
        validar_evento({"action": "completed", "repository": run["repository"], "workflow_run": run}, REPOSITORIO) != sha
        or (run["id"], run["run_attempt"]) != (execucao, tentativa)
        or (run["repository"]["id"], run["head_repository"]["id"]) != (repositorio, repositorio)
    ):
        raise ValueError("Tentativa da CI diverge do evento autorizado")
    jobs = json.loads(consultar_actions(f"{caminho}/jobs?per_page=100"))
    checks = [job for job in jobs["jobs"] if job["name"] == "Build e testes"]
    if jobs["total_count"] != len(jobs["jobs"]) or len(checks) != 1:
        raise ValueError("Check Build e testes ausente ou ambíguo na tentativa autorizada")
    check = checks[0]
    # A rota de jobs já está vinculada à tentativa validada acima.
    if (
        (check["run_id"], check["head_sha"]) != (execucao, sha)
        or check.get("run_attempt", tentativa) != tentativa
        or (check["status"], check["conclusion"]) != ("completed", "success")
    ):
        raise ValueError("Check Build e testes sem sucesso na tentativa autorizada")


def selecionar_artefato(execucao, tentativa, repositorio, sha, app):
    nome = f"bootjar-{app}-{sha}-{execucao}-{tentativa}"
    dados = json.loads(consultar_actions(f"runs/{execucao}/artifacts?{urlencode({'name': nome})}"))
    artefatos = dados["artifacts"]
    if dados["total_count"] != 1 or len(artefatos) != 1 or artefatos[0]["name"] != nome:
        raise ValueError(f"Artefato ausente ou ambíguo para {app} na tentativa autorizada")
    artefato = artefatos[0]
    origem = artefato["workflow_run"]
    if (
        origem["id"] != execucao or origem["head_sha"] != sha or origem["head_branch"] != "main"
        or (origem["repository_id"], origem["head_repository_id"]) != (repositorio, repositorio)
        or artefato["expired"] is not False
        or type(artefato["id"]) is not int or artefato["id"] <= 0
        or not re.fullmatch(r"sha256:[a-f0-9]{64}", artefato.get("digest") or "")
    ):
        raise ValueError(f"Identidade, validade ou digest do artefato incompatível para {app}")
    return artefato


def baixar_artefato(artefato):
    try:
        consultar_actions(f"artifacts/{artefato['id']}/zip")
    except HTTPError as erro:
        with erro:
            destino = erro.headers.get("Location", "")
            url = urlsplit(destino)
            if erro.code != 302 or url.scheme != "https" or not url.hostname or url.username is not None:
                raise ValueError(f"Download do artefato indisponível na API do GitHub (HTTP {erro.code})") from None
        try:
            corpo, _ = obter(destino, {})
        except HTTPError as erro_download:
            with erro_download:
                raise ValueError(f"Download do ZIP da CI indisponível (HTTP {erro_download.code})") from None
        except (OSError, ValueError, HTTPException):
            raise ValueError("Falha de transporte ao baixar o ZIP da CI") from None
        digest = "sha256:" + hashlib.sha256(corpo).hexdigest()
        if digest != artefato["digest"]:
            raise ValueError("Digest do ZIP diverge da API de artefatos")
        return corpo
    raise ValueError("API de artefatos não retornou a URL temporária esperada")


def extrair_jar(corpo, contexto, origem_esperada):
    with ZipFile(io.BytesIO(corpo)) as arquivo:
        entradas = arquivo.infolist()
        if sorted(entrada.filename for entrada in entradas) != ["app.jar", "origem.json"] or any(
            entrada.is_dir() or stat.S_IFMT(entrada.external_attr >> 16) not in (0, stat.S_IFREG)
            for entrada in entradas
        ):
            raise ValueError("ZIP deve conter somente os arquivos regulares app.jar e origem.json")
        origem = json.loads(arquivo.read("origem.json"))
        hash_jar = origem.get("sha256Jar") or ""
        if origem != {**origem_esperada, "sha256Jar": hash_jar} or not re.fullmatch(r"[a-f0-9]{64}", hash_jar):
            raise ValueError("Manifesto de origem ou hash do JAR incompatível")
        with arquivo.open("app.jar") as jar:
            if hashlib.file_digest(jar, "sha256").hexdigest() != hash_jar:
                raise ValueError("Hash do JAR diverge do manifesto de origem")
        contexto.mkdir()
        with arquivo.open("app.jar") as jar, (contexto / "app.jar").open("xb") as destino:
            shutil.copyfileobj(jar, destino)
    return hash_jar


def preparar_artefato():
    identidade()
    app = os.environ["APP"]
    execucao, tentativa, repositorio, sha = referencia_ci()
    if sha != os.environ["SOURCE_SHA"]:
        raise ValueError("SHA da CI diverge do checkout autorizado")
    dockerfile = Path(app, "Dockerfile").read_text(encoding="utf-8")
    digests = re.findall(r"^FROM [^\s@]+@(sha256:[a-f0-9]{64}) AS build$", dockerfile, flags=re.MULTILINE)
    if len(digests) != 1:
        raise ValueError("Dockerfile sem digest único para o JDK de build")
    origem = {
        "repositorio": REPOSITORIO, "shaGit": sha, "execucaoCi": execucao, "tentativaCi": tentativa,
        "aplicacao": app, "digestJdk": digests[0],
    }
    artefato = selecionar_artefato(execucao, tentativa, repositorio, sha, app)
    runner = Path(os.environ["RUNNER_TEMP"])
    hash_jar = extrair_jar(baixar_artefato(artefato), runner / "contexto-publicacao", origem)
    registro = {**origem, "artefatoCi": artefato["id"], "digestArtefato": artefato["digest"], "sha256Jar": hash_jar}
    (runner / "origem-bootjar.json").write_text(json.dumps(registro, indent=2) + "\n", encoding="utf-8")


def origem_jar():
    caminho = Path(os.environ["RUNNER_TEMP"]) / "origem-bootjar.json"
    return json.loads(caminho.read_text(encoding="utf-8"))


def coordenadas_embutidas(biblioteca, nome):
    coordenadas = set()
    for entrada in biblioteca.infolist():
        caminho = re.fullmatch(r"META-INF/maven/([^/]+)/([^/]+)/pom\.properties", entrada.filename)
        if not caminho:
            continue
        grupo, artefato = caminho.groups()
        propriedades = dict(
            linha.split("=", 1) for linha in biblioteca.read(entrada).decode("latin-1").splitlines()
            if linha.startswith(("groupId=", "artifactId=", "version="))
        )
        versao = propriedades.get("version")
        if not versao:
            continue
        if (propriedades.get("groupId"), propriedades.get("artifactId")) != (grupo, artefato):
            raise ValueError(f"Coordenadas Maven incompatíveis em {nome}")
        coordenadas.add((grupo, artefato, versao))
    return sorted(coordenadas)


def inventariar_bibliotecas(jar):
    bibliotecas = {}
    with ZipFile(jar) as bootjar:
        for entrada in bootjar.infolist():
            if not entrada.filename.startswith("BOOT-INF/lib/") or not entrada.filename.endswith(".jar"):
                continue
            if not re.fullmatch(r"BOOT-INF/lib/[A-Za-z0-9_.+\-]+\.jar", entrada.filename):
                raise ValueError("Caminho inválido em BOOT-INF/lib")
            caminho = "app/app.jar/" + entrada.filename
            if caminho in bibliotecas:
                raise ValueError(f"JAR duplicado em BOOT-INF/lib: {entrada.filename}")
            with ZipFile(io.BytesIO(bootjar.read(entrada))) as biblioteca:
                bibliotecas[caminho] = coordenadas_embutidas(biblioteca, entrada.filename.rsplit("/", 1)[1])
    if not bibliotecas:
        raise ValueError("BootJAR sem inventário em BOOT-INF/lib")
    return bibliotecas


def entrada_regular(arquivo, nome):
    entradas = [entrada for entrada in arquivo.getmembers() if entrada.name == nome]
    if len(entradas) != 1 or not entradas[0].isfile():
        raise ValueError("Manifesto ou configuração do archive ausente, duplicado ou não regular")
    return arquivo.extractfile(entradas[0])


def digest_configuracao(caminho):
    with tarfile.open(caminho) as arquivo:
        with entrada_regular(arquivo, "manifest.json") as manifesto_archive:
            imagens = json.load(manifesto_archive)
        if len(imagens) != 1:
            raise ValueError("Archive deve conter somente a imagem analisada")
        nome = imagens[0]["Config"]
        with entrada_regular(arquivo, nome) as config:
            hash_config = hashlib.file_digest(config, "sha256").hexdigest()
        if nome.startswith("blobs/sha256/") and nome != f"blobs/sha256/{hash_config}":
            raise ValueError("Digest do blob de configuração diverge do conteúdo do archive")
    return f"sha256:{hash_config}"


def validar_jar_empacotado():
    imagem, tag = identidade()
    imagem_id = executar("docker", "image", "inspect", "--format", "{{.Id}}", f"{imagem}:{tag}", capturar=True).strip()
    if not re.fullmatch(r"sha256:[a-f0-9]{64}", imagem_id):
        raise ValueError("Identificador inválido da imagem local")
    container = executar("docker", "create", imagem_id, capturar=True).strip()
    try:
        with tempfile.TemporaryFile() as arquivo:
            subprocess.run(("docker", "cp", f"{container}:/app/app.jar", "-"), stdout=arquivo, check=True)
            arquivo.seek(0)
            with tarfile.open(fileobj=arquivo) as conteudo:
                entrada = conteudo.getmember("app.jar")
                if not entrada.isfile():
                    raise ValueError("Arquivo /app/app.jar da imagem não é regular")
                with conteudo.extractfile(entrada) as jar:
                    if os.environ["REUTILIZADA"] != "true":
                        digest = hashlib.file_digest(jar, "sha256").hexdigest()
                        if digest != origem_jar()["sha256Jar"]:
                            raise ValueError("Hash do JAR empacotado diverge do artefato da CI")
                        jar.seek(0)
                    bibliotecas = inventariar_bibliotecas(jar)
    finally:
        executar("docker", "rm", container, capturar=True)
    runner = Path(os.environ["RUNNER_TEMP"])
    archive = runner / "imagem.tar"
    # O JAR e o TAR vêm da mesma imagem local, mesmo se a tag mudar.
    executar("docker", "image", "save", "--output", str(archive), imagem_id)
    inventario = {"idImagem": digest_configuracao(archive), "bibliotecas": bibliotecas}
    (runner / "bibliotecas-java.json").write_text(json.dumps(inventario), encoding="utf-8")


def manifesto():
    imagem, tag = identidade()
    nome = imagem.removeprefix("ghcr.io/")
    credencial = base64.b64encode(f"{os.environ['GITHUB_ACTOR']}:{os.environ['GHCR_TOKEN']}".encode()).decode()
    consulta = urlencode({"service": "ghcr.io", "scope": f"repository:{nome}:pull"})
    corpo, _ = obter(f"https://ghcr.io/token?{consulta}", {"Authorization": f"Basic {credencial}"})
    token = json.loads(corpo)["token"]
    try:
        corpo, headers = obter(f"https://ghcr.io/v2/{nome}/manifests/{tag}", {
            "Authorization": f"Bearer {token}", "Accept": ", ".join(MANIFESTOS),
        })
    except HTTPError as erro:
        if erro.code == 404:
            codigos = {item["code"] for item in json.loads(erro.read()).get("errors", [])}
            if codigos and codigos <= {"MANIFEST_UNKNOWN", "NAME_UNKNOWN"}:
                return None
        raise ValueError(f"Consulta GHCR falhou: HTTP {erro.code}") from None
    digest = "sha256:" + hashlib.sha256(corpo).hexdigest()
    dados = json.loads(corpo)
    if headers.get("Docker-Content-Digest") != digest or dados.get("mediaType") not in MANIFESTOS:
        raise ValueError("Manifesto GHCR incompatível ou digest inválido")
    return {"digest": digest, "config": dados["config"]["digest"]}


def validar_imagem(referencia):
    imagem = json.loads(executar("docker", "image", "inspect", referencia, capturar=True))[0]
    labels = imagem["Config"].get("Labels") or {}
    if not (
        imagem["Os"] == "linux" and imagem["Architecture"] == "amd64"
        and imagem["Config"]["User"] == "10001:10001"
        and labels.get("org.opencontainers.image.source") == FONTE
        and labels.get("org.opencontainers.image.revision") == os.environ["SOURCE_SHA"]
        and labels.get("org.opencontainers.image.created") == os.environ["CREATED"]
    ):
        raise ValueError("Imagem incompatível com origem, plataforma, labels ou usuário esperados")


def consultar():
    imagem, tag = identidade()
    existente = manifesto()
    if existente:
        referencia = f"{imagem}@{existente['digest']}"
        executar("docker", "pull", referencia)
        validar_imagem(referencia)
        executar("docker", "tag", referencia, f"{imagem}:{tag}")
    saida("digest", existente["digest"] if existente else "")


def reconciliar_bibliotecas(bibliotecas, pacotes, app):
    pendentes = set(bibliotecas)
    interna = BIBLIOTECA_INTERNA if app in APLICACOES_SIGNATARIA else None
    pendentes.discard(interna)
    observados = set()
    for pacote in pacotes:
        caminho = pacote.get("FilePath", "")
        if not caminho.startswith(PREFIXO_BIBLIOTECAS):
            continue
        grupo, _, artefato = pacote.get("Name", "").partition(":")
        versao = pacote.get("Version", "")
        coordenada = (grupo, artefato, versao)
        chave = (caminho, None if caminho == interna else coordenada)
        if caminho not in bibliotecas or chave in observados:
            raise ValueError("Relatório Java contém caminho inexistente ou pacote duplicado em BOOT-INF/lib")
        observados.add(chave)
        if caminho == interna:
            continue
        coordenadas = [tuple(gav) for gav in bibliotecas[caminho] if gav[1] == artefato]
        purl = (pacote.get("Identifier") or {}).get("PURL", "")
        identidade_purl, _, parametros = purl.partition("?")
        classificadores = parse_qs(parametros).get("classifier", [])
        sufixo = f"-{classificadores[0]}" if classificadores else ""
        principal = caminho == f"{PREFIXO_BIBLIOTECAS}{artefato}-{versao}{sufixo}.jar"
        if (
            not grupo or not artefato or not versao
            or len(classificadores) > 1
            or (purl and unquote(identidade_purl) != f"pkg:maven/{grupo}/{artefato}@{versao}")
            or (principal and coordenadas and coordenadas != [coordenada])
            or (not principal and (classificadores or coordenada not in coordenadas))
        ):
            raise ValueError(f"Identidade ou versão divergente no inventário Java: {caminho.removeprefix(PREFIXO_BIBLIOTECAS)}")
        if principal:
            if caminho not in pendentes:
                raise ValueError("Relatório Java contém mais de um pacote principal para o mesmo caminho em BOOT-INF/lib")
            pendentes.remove(caminho)
    if pendentes:
        nomes = ", ".join(caminho.removeprefix(PREFIXO_BIBLIOTECAS) for caminho in sorted(pendentes))
        raise ValueError(f"Inventário Java incompleto: {nomes}")


def avaliar_vulnerabilidades(relatorio, inventario, app):
    resultados = relatorio.get("Results", [])
    tem_so = any(item.get("Class") == "os-pkgs" for item in resultados)
    pacotes_java = [
        pacote
        for item in resultados
        if item.get("Class") == "lang-pkgs" and item.get("Type") == "jar"
        for pacote in item.get("Packages", [])
    ]
    if not tem_so or not pacotes_java:
        raise ValueError("Relatório deve incluir SO e dependências do runtime Java")
    if (relatorio.get("Metadata") or {}).get("ImageID") != inventario["idImagem"]:
        raise ValueError("Identificador da imagem analisada diverge da imagem inventariada")
    vulnerabilidades = [v for item in resultados for v in item.get("Vulnerabilities", [])]
    contagem = Counter(v["Severity"] for v in vulnerabilidades)
    print("Vulnerabilidades por severidade:", json.dumps(dict(contagem), sort_keys=True))
    if contagem["CRITICAL"]:
        raise ValueError("Publicação bloqueada: vulnerabilidade CRITICAL requer avaliação")
    reconciliar_bibliotecas(inventario["bibliotecas"], pacotes_java, app)


def fixar_indice_java():
    registry, imagem = REPOSITORIO_INDICE_JAVA.split("/", 1)
    corpo, headers = obter(f"https://{registry}/v2/{imagem}/manifests/1", {
        "Accept": ", ".join(MANIFESTOS),
    })
    digest = "sha256:" + hashlib.sha256(corpo).hexdigest()
    dados = json.loads(corpo)
    if (
        headers.get("Docker-Content-Digest") != digest or dados.get("mediaType") not in MANIFESTOS
        or [item.get("mediaType") for item in dados.get("layers", [])]
        != ["application/vnd.aquasec.trivy.javadb.layer.v1.tar+gzip"]
    ):
        raise ValueError("Manifesto do índice Java incompatível ou digest inválido")
    saida("referencia", f"{REPOSITORIO_INDICE_JAVA}@{digest}")


def arquivo_indice_java():
    return Path(os.environ["SCAN_DIR"]) / f"{os.environ['APP']}-indice-java.json"


def registrar_indice_java():
    referencia = os.environ["JAVA_DB_REFERENCIA"]
    repositorio, _, digest = referencia.partition("@")
    if repositorio != REPOSITORIO_INDICE_JAVA or not re.fullmatch(r"sha256:[a-f0-9]{64}", digest):
        raise ValueError("Referência inválida do índice Java usado no scan")
    caminho = Path(os.environ["SCAN_DIR"]) / "trivy-cache/java-db/metadata.json"
    metadados = json.loads(caminho.read_text(encoding="utf-8"))
    atualizado = metadados["UpdatedAt"]
    if metadados.get("Version") != 1 or datetime.fromisoformat(atualizado).tzinfo is None:
        raise ValueError("Metadados incompatíveis do índice Java usado no scan")
    registro = {"referencia": referencia, "digestOCI": digest, "atualizadoEm": atualizado}
    arquivo_indice_java().write_text(json.dumps(registro, indent=2) + "\n", encoding="utf-8")
    print("Índice Java usado no scan:", json.dumps(registro))


def publicar():
    imagem, tag = identidade()
    if manifesto() is not None:
        raise ValueError("Tag apareceu após a consulta; não sobrescrever. Reexecutar para verificar/reutilizar")
    config = digest_configuracao(Path(os.environ["RUNNER_TEMP"]) / "imagem.tar")
    executar("docker", "push", f"{imagem}:{tag}")
    publicado = manifesto()
    if publicado is None or publicado["config"] != config:
        raise ValueError("Config publicada diverge da imagem construída")
    saida("digest", publicado["digest"])


def registrar():
    imagem, tag = identidade()
    digest = os.environ["DIGEST"]
    remoto = manifesto()
    if remoto is None or remoto["digest"] != digest:
        raise ValueError("Tag remota mudou antes do registro de rastreabilidade")
    registro = {
        "imagem": imagem, "shaGit": os.environ["SOURCE_SHA"], "tag": tag,
        "plataforma": "linux/amd64", "digestOCI": digest,
        "workflow": f"{FONTE}/actions/runs/{int(os.environ['GITHUB_RUN_ID'])}",
        "indiceJava": json.loads(arquivo_indice_java().read_text(encoding="utf-8")),
    }
    reutilizada = os.environ["REUTILIZADA"] == "true"
    registro["reutilizada"] = reutilizada
    if not reutilizada:
        registro["bootjarCi"] = origem_jar()
    destino = Path(os.environ["RUNNER_TEMP"]) / f"{os.environ['APP']}-publicacao.json"
    destino.write_text(json.dumps(registro, indent=2) + "\n", encoding="utf-8")
    with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as resumo:
        resumo.write("| Campo | Valor |\n|---|---|\n")
        for campo, valor in registro.items():
            resumo.write(f"| {campo} | `{valor}` |\n")


def main():
    comando = sys.argv[1]
    if comando == "autorizar":
        autorizar()
    elif comando == "validar-ci":
        validar_ci()
    elif comando == "preparar-artefato":
        preparar_artefato()
    elif comando == "validar-jar":
        validar_jar_empacotado()
    elif comando == "consultar":
        consultar()
    elif comando == "validar":
        imagem, tag = identidade()
        validar_imagem(f"{imagem}:{tag}")
    elif comando == "fixar-indice-java":
        fixar_indice_java()
    elif comando == "vulnerabilidades":
        registrar_indice_java()
        caminho = Path(os.environ["SCAN_DIR"]) / f"{os.environ['APP']}-vulnerabilidades.json"
        inventario = Path(os.environ["RUNNER_TEMP"]) / "bibliotecas-java.json"
        avaliar_vulnerabilidades(
            json.loads(caminho.read_text(encoding="utf-8")),
            json.loads(inventario.read_text(encoding="utf-8")), os.environ["APP"],
        )
    elif comando == "publicar":
        publicar()
    elif comando == "registrar":
        registrar()
    else:
        raise ValueError("Comando desconhecido")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, TypeError, OSError, BadZipFile, tarfile.TarError, subprocess.CalledProcessError) as erro:
        # Não imprimir respostas HTTP, credenciais ou detalhes de subprocessos.
        if isinstance(erro, HTTPError):
            motivo = f"HTTP {erro.code} durante a consulta de publicação"
        else:
            motivo = str(erro) if type(erro) is ValueError else type(erro).__name__
        print(f"Publicação interrompida: {motivo}", file=sys.stderr)
        sys.exit(1)
