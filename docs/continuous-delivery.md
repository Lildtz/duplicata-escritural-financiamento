# Entrega 4.5 — Continuous Delivery

O [PR #4](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/4)
integrou a **4.5.1** e a **4.5.2** à `main` no merge
`01783f8dc86f1abd100cecbb2f07a6cda443282b`. As duas imagens foram publicadas no
GHCR e a publicação remota foi validada. A **4.5.3 — Deployment remoto** foi
deliberadamente postergada para o final do projeto. Nenhum deployment remoto foi
realizado.

A entrega começou na branch `feat/4.5-cd`, criada da `origin/main` em
`42be1338dce4cf305318779ce7ccf54b5bbd1796`. A 4.4 foi integrada pelo
[PR #3](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/3);
o [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/44280078489)
foi aprovado. O baseline informado no encerramento é de 324 testes Gradle e
seis testes PromQL. A **4.5.1 foi aprovada tecnicamente em Code Review, sem
achados bloqueantes**, e versionada em `49c4c51cb9dfc12f50830d01167a77678ead53c7`.
O **Code Review da 4.5.2** aprovou a remediação com Boot 4.1.2. Os novos scans
locais passaram na guarda de vulnerabilidades, sem CRITICAL/HIGH detectadas.
Os achados MEDIUM/LOW permanecem registrados.

## Estratégia e limites

| Incremento | Decisão | Estado |
|---|---|---|
| 4.5.1 — Empacotamento | Uma imagem por aplicação, build multi-stage com Wrapper, JRE 21 e usuário não root | Integrada à `main` pelo PR #4 em `01783f8` |
| 4.5.2 — Publicação | GitHub Actions → GHCR, após CI de push aprovado na `main` | Integrada à `main` pelo PR #4 em `01783f8`. Publicação remota validada para as duas imagens |
| 4.5.3 — Deployment remoto | Definir destino, custos e operação antes de provisionar | Postergado para o final do projeto, sem deployment remoto realizado |

Digests OCI comprovados no GHCR para o merge `01783f8`.

| Aplicação | Digest OCI |
|---|---|
| Banco DUP | `sha256:9d4f7c4ab7f293e3b6a6c95c73aab01e4c47143dc39619f81fbaa3892a80c069` |
| Signatária | `sha256:1e3d389b6fb4df67fc5a795553aa08932a603cdfa8e8101ed476dababb823b5c` |

Na 4.5.1, o problema era executar as duas aplicações da época sem depender do
JDK ou de um JAR preexistente na máquina de quem executa o build. Foram consideradas três alternativas:

1. Copiar JARs produzidos no host: Dockerfile menor, mas depende de um build
   anterior e pode empacotar artefato desatualizado.
2. Dockerfiles multi-stage por aplicação: o Wrapper compila dentro de um JDK
   fixado e somente o JAR executável passa para o JRE. **Opção escolhida.**
3. Buildpacks ou Dockerfile parametrizado: adicionam convenções/configuração
   desnecessárias para apenas duas aplicações.

Os três Dockerfiles curtos repetem o setup comum deliberadamente. Isso mantém os
comandos explícitos, sem script genérico, imagem-base própria ou nova dependência.
O contexto é a raiz do monorepo. Os Dockerfiles copiam os build scripts
dos subprojetos incluídos em `settings.gradle.kts`. O Banco DUP copia apenas
suas fontes de produção. A API e o Worker da Signatária copiam suas fontes
e a Java Library interna `duplicata-escritural-signataria-processamento`,
com as migrations, em bootJARs separados. A CI arquiva os três bootJARs executáveis.

O checkout Windows pode converter o `gradlew` para CRLF. O build normaliza
somente essa cópia interna para LF antes de chamar `sh ./gradlew`, sem alterar
o Wrapper versionado ou depender de seu bit executável no host.

As tarefas são `:duplicata-escritural-financiamento-api:bootJar`,
`:duplicata-escritural-signataria-api:bootJar` e
`:duplicata-escritural-signataria-worker:bootJar`. O Dockerfile seleciona o
único JAR de `build/libs` gerado por `bootJar` e o renomeia para `/app/app.jar`;
não depende da versão no nome. `bootJar` não executa testes. O CI obrigatório
**Build e testes**, incluindo os verticais e PromQL, continua sendo necessário.

## Bases, repetibilidade e segurança

As bases oficiais Eclipse Temurin são `21.0.13.1_2-jdk-noble` no build e
`21.0.13.1_2-jre-noble` no runtime, ambas fixadas por digest de índice OCI nos
Dockerfiles. Java permanece na versão principal 21. A 4.5.1 foi validada com
Spring Boot 4.1.1; a remediação da 4.5.2 atualiza somente a declaração central
para 4.1.2. Dependency management 1.1.7 e Wrapper Gradle 9.8.0 permanecem inalterados.

O build não usa Gradle global, cache/JAR do host ou instalações `apt` variáveis.
As versões de dependências continuam controladas pelos build scripts e BOMs
existentes. Os arquivos de archive são reproduzíveis por padrão no Gradle 9.
Não há dependency locking/verificação de todos os checksums no projeto; também
não se promete igualdade de digest da imagem OCI entre builds (metadados e
proveniência podem variar). O teste de repetibilidade compara o SHA-256 dos JARs.
Builds sem cache precisam de rede para registry, distribuição Gradle e Maven.

O `.dockerignore` admite somente scripts do build, Wrapper e `src/main` dos
subprojetos cujas fontes entram no build. Exclui `.git`, `.agents`, `.codex`, `.idea`, `.gradle`, `build`, testes,
relatórios, infraestrutura, `.env*` e arquivos privados. Há exclusões adicionais
para arquivos ocultos, `secrets` e chaves/keystores entre as fontes. Isso não
substitui revisar fontes: um segredo escrito em Java/YAML de produção entraria
no JAR. A configuração pública preexistente contém defaults de banco local;
eles não são credenciais de ambiente e devem ser substituídos no runtime.

A inspeção do contexto deve considerar a semântica de reinclusão do Docker:
permitir um diretório pode permitir seus descendentes. As exclusões intermediárias
dos subprojetos e de `src` mantêm somente `src/main` e os build scripts permitidos.

A imagem final acrescenta apenas o JAR ao JRE e um usuário/grupo `app` de UID/GID
`10001:10001`. O JAR é somente leitura. Não há JDK, Wrapper, fontes, testes ou
cache Gradle no runtime. O entrypoint em formato exec executa Java como PID 1,
recebendo SIGTERM diretamente. Não há shell intermediário ou perfil implícito.
O JRE Ubuntu inclui utilitários de sistema; não é uma imagem distroless.
Atualizar digests exige decisão explícita e nova validação de segurança.

Referências: [Docker: multi-stage e fixação de bases](https://docs.docker.com/build/building/best-practices/),
[Gradle: archives reproduzíveis](https://docs.gradle.org/current/userguide/working_with_files.html#sec:reproducible_archives).

## Build e execução local

Execute na raiz, com Docker Desktop em modo Linux:

```powershell
docker build --progress=plain -f duplicata-escritural-financiamento-api/Dockerfile -t duplicata-escritural-financiamento-api:4.5.1-local .
docker build --progress=plain -f duplicata-escritural-signataria-api/Dockerfile -t duplicata-escritural-signataria-api:4.5.1-local .
docker build --progress=plain -f duplicata-escritural-signataria-worker/Dockerfile -t duplicata-escritural-signataria-worker:local .
```

As tags acima são exclusivamente locais. Nenhuma imagem é publicada nesta etapa.
`EXPOSE` documenta 8080/8081/8082; a publicação das portas cabe ao administrador do ambiente. Os exemplos das APIs usam
somente `127.0.0.1` no host e portas alternativas para coexistir com as JVMs locais.
O bind interno padrão da aplicação permite o encaminhamento Docker; não sobrescreva
a segurança da 4.4 para habilitar monitoramento em containers.

Banco DUP sem perfil: inicia bootstrap/Actuator, sem integração ou token:

```powershell
docker run -d --name dup-451-banco -p 127.0.0.1:18080:8080 duplicata-escritural-financiamento-api:4.5.1-local
curl.exe --fail http://127.0.0.1:18080/actuator/health
```

Signatária API sem perfil: requer PostgreSQL com schema migrado e bloqueia as
rotas de negócio. Use o PostgreSQL local provisionado
conforme o [guia local](../infra/local/README.md), sem remover volumes.
No Docker Desktop, `localhost` dentro do container é o próprio container;
para banco publicado no host, utilize `host.docker.internal` e a porta real.
Defina privadamente `ESCRITURADORA_DB_USERNAME` e `ESCRITURADORA_DB_PASSWORD`
no ambiente do terminal, além do host, porta e nome do banco escolhido:

```powershell
$env:ESCRITURADORA_DB_HOST = 'host.docker.internal'
# Defina ESCRITURADORA_DB_PORT e ESCRITURADORA_DB_NAME conforme seu banco.
# Usuário e senha devem estar no ambiente privado, sem valores em comandos.
docker run --rm --env ESCRITURADORA_DB_HOST --env ESCRITURADORA_DB_PORT --env ESCRITURADORA_DB_NAME --env ESCRITURADORA_DB_USERNAME --env ESCRITURADORA_DB_PASSWORD duplicata-escritural-signataria-api:4.5.1-local migrar
docker run -d --name dup-451-signataria -p 127.0.0.1:18081:8081 --env ESCRITURADORA_DB_HOST --env ESCRITURADORA_DB_PORT --env ESCRITURADORA_DB_NAME --env ESCRITURADORA_DB_USERNAME --env ESCRITURADORA_DB_PASSWORD duplicata-escritural-signataria-api:4.5.1-local
curl.exe --fail http://127.0.0.1:18081/actuator/health
```

Para exercitar o fluxo local completo, inicie também o Worker conforme o
[roteiro da Signatária](../infra/local/README.md#composição-local-da-signatária).

O health pode demorar enquanto a JVM inicializa. Aguarde HTTP 200 e JSON
`status=UP`; não considere apenas `docker run` como sucesso. O health da
Signatária depende do banco; o do Banco DUP não prova conexão à Signatária.
Não se acrescentou `HEALTHCHECK` à imagem: a sonda HTTP do ambiente deve consultar
`/actuator/health`, sem instalar ferramenta adicional apenas para essa função.

Em ambos, confira `/actuator/prometheus`, `/actuator/env`, `/actuator/configprops`
e `/actuator/metrics`: não devem retornar 200 sem autorização. Na Signatária sem
perfil, `/v3/api-docs` e `/api/v1/autorizacoes-consulta` também ficam bloqueados.

```powershell
docker image inspect duplicata-escritural-financiamento-api:4.5.1-local --format '{{.Config.User}} {{json .Config.Entrypoint}}'
docker run --rm --network none --entrypoint id duplicata-escritural-financiamento-api:4.5.1-local
docker run --rm --network none --entrypoint java duplicata-escritural-signataria-api:4.5.1-local -version
docker stop --time 30 dup-451-banco dup-451-signataria
docker inspect dup-451-banco dup-451-signataria --format '{{.Name}} exit={{.State.ExitCode}} oom={{.State.OOMKilled}}'
docker rm dup-451-banco dup-451-signataria
```

Confirme também os logs de graceful shutdown; exit 137 ou timeout exige
investigação. Remova somente os containers da prova, após encerrados, sem `-v`.
Não use `down -v` nem prune. Credenciais em variáveis são visíveis a quem controla
o daemon Docker; isto é uma prova local em host confiável.

## Perfil local e integração

Nenhum Dockerfile ativa `local` ou `monitoramento`. Quando necessário, passe
`SPRING_PROFILES_ACTIVE=local` em runtime. Na Signatária, monte o arquivo privado
de hashes/identidades conforme o [provisionamento existente](autorizacao-consulta.md#identidades-e-provisionamento-local)
em modo somente leitura, legível pelo UID 10001; aponte
`SPRING_CONFIG_ADDITIONAL_LOCATION=file:/config/identidades.yml` para o destino
real do mount. Nunca copie esse arquivo para a imagem. O agendador continua
desabilitado; sua habilitação exige configuração explícita já documentada.

No Banco DUP em `local`, passe `SIGNATARIA_TOKEN` por ambiente e configure
`SIGNATARIA_URL_BASE`, `SIGNATARIA_TIMEOUT_CONEXAO` (default `2s`) e
`SIGNATARIA_TIMEOUT_LEITURA` (default `5s`). O token deve corresponder ao hash e
Financiador provisionados na Signatária. Configuração ausente/inválida impede
o startup, como antes. Não se adicionou nova credencial padrão.

A validação existente de `ConexaoSignataria` exige HTTPS, exceto HTTP em
`localhost`, `127.0.0.1` ou `[::1]`. Logo, `http://signataria:8081` e
`http://host.docker.internal:8081` são inválidos. Não altere essa fronteira para
conectar containers. Uma prova local pode compartilhar o namespace de rede da
Signatária via `--network container:dup-451-signataria`, usando
`SIGNATARIA_URL_BASE=http://127.0.0.1:8081`. Nesse caso, publique **ambas** as portas
loopback ao criar o container da Signatária e não use `-p` no Banco DUP.
Essa topologia é somente para teste local; implantação com redes distintas
precisará de HTTPS e configuração explícita.

O perfil `monitoramento` continua restrito a `local` e `server.address=127.0.0.1`.
Sua coleta em containers exigiria outra avaliação de rede/segurança. O Compose
de monitoramento da 4.4 permanece inalterado e não integra esta prova.

## Validação local da 4.5.1 — 18/11/2026

**Aprovação técnica em Code Review: sem achados bloqueantes.** O aceite preserva
as evidências abaixo: duas imagens construídas e validadas localmente, 324 testes
Gradle e seis PromQL aprovados, health, segurança básica, graceful shutdown e
SHA-256 idêntico dos JARs recompilados. Somente texto de documentação foi ajustado
para registrar a aprovação; builds e testes não foram repetidos. As ressalvas
sobre CVEs, ARM64, autenticação local e ausência de teste completo do fluxo
financeiro pelos containers permanecem válidas.

Execução real no Docker Desktop 4.91.0, Engine 29.8.0, Linux/amd64:

- Os builds das imagens do Banco DUP e da Signatária API passaram nessa revisão anterior ao Worker.
  A etapa Gradle sem cache levou **5min53s** no Banco DUP e **6min36s** na
  Signatária, além de download/exportação das bases. Nova execução com o contexto
  final restrito reutilizou as camadas e passou para ambas.
- A tentativa inicial identificou CRLF no Wrapper do checkout Windows. A
  normalização interna para LF corrigiu os dois builds; não se alterou o Wrapper.
- `docker image inspect`, `docker image history` e execução com entrypoints
  `id`, `sh` e `java -version` confirmaram UID/GID 10001, JRE **21.0.13+9**,
  entrypoint Java direto, JAR somente leitura e ausência de `javac`, Gradle,
  `/workspace` e cache Gradle no runtime. Nenhum perfil, token ou variável de
  banco foi incorporado ao ambiente/histórico das imagens.
- Exportação do contexto com `FROM scratch`/`COPY . /` e inspeção dos caminhos:
  **77 arquivos permitidos**, sem Git, arquivos privados, testes ou relatórios.
  Os dois JARs finais foram extraídos e inspecionados: 252/351 entradas,
  manifests Spring Boot 4.1.1 e nenhuma entrada privada/de build/testes detectada.
  A revisão não detectou segredos privados no contexto; os defaults públicos de
  desenvolvimento preexistentes continuam no `application.yml` original.
- Sem perfil explícito, health de ambas em HTTP 200/`UP`. Banco DUP retornou
  404 para `prometheus`, `env`, `configprops` e `metrics`; Signatária retornou
  401 para esses caminhos, OpenAPI e a rota de autorizações consultada sem token.
- Com `local`, as duas imagens iniciaram com health 200/`UP`; a Signatária
  retornou OpenAPI 200, metrics sem Bearer 401 e com Bearer efêmero 200.
  Prometheus permaneceu bloqueado: 401 na Signatária e 404 no Banco DUP.
  O Banco DUP iniciou com token externo e URL HTTP em loopback, compartilhando
  somente para essa prova o namespace de rede da Signatária. Não se executou um
  novo fluxo financeiro pelos containers; a suíte vertical existente passou.
- As portas da prova foram publicadas apenas em `127.0.0.1:18080/18081/18082`.
  O PostgreSQL já ativo `duplicata-442-prova-398ea737`, publicado em loopback
  na porta 15442, recebeu somente um banco isolado da prova. Quatro migrations
  ficaram registradas com sucesso. Esse banco foi removido após os testes;
  nenhum dado anterior ou volume foi removido/alterado pela prova.
- As quatro JVMs (duas aplicações × default/local) encerraram via
  `docker stop --time 30` com **graceful shutdown completo, exit 143 e sem OOM**.
  Exit 143 corresponde ao SIGTERM recebido, sem encerramento forçado por timeout.
  Containers da prova removidos; PostgreSQL, Prometheus e Grafana preexistentes
  permaneceram ativos.
- O `clean build` padrão encontrou o JAR da Signatária bloqueado pela aplicação
  local existente. Sem interrompê-la, repetiu-se o build com um init script
  temporário que direciona `layout.buildDirectory` de cada projeto para
  `.gradle/entrega451-verificacao/<nome do projeto>`. Comando:
  `.\gradlew.bat -I .gradle/entrega451-verificacao.init.gradle clean build --no-daemon --console=plain`.
  Resultado: **4min05s, 324/324 testes** (125 Banco DUP, 199 Signatária),
  incluindo dez verticais, zero falhas, erros ou ignorados. Os **seis testes
  PromQL** passaram novamente em `promtool` 3.13.5, sem rede ou secrets.
- Recompilação limpa dentro dos estágios de build, com `--network none` e
  `clean bootJar --offline --no-daemon --console=plain`: **59s/1min02s**,
  comparação byte a byte via `cmp` aprovada nas duas aplicações. Os hashes
  coincidiram com os JARs extraídos das imagens finais:

| Aplicação | SHA-256 do JAR |
|---|---|
| Banco DUP | `7706eab573e47cb19d3f65eb65b2eadcb88b80cbd12b5197dde59e5a6029b03f` |
| Signatária | `6fd9d49e95a8997e37da9b22967aecc962360e5aeb701ae08e3f4ac4ff6b055a` |

Não foram executados scan de CVEs, build ARM64, publicação, deploy ou rollback
remoto. A prova de health/configuração não substitui validação de produção.
As imagens continuam sujeitas às dependências e à autenticação local existentes.

## 4.5.2 — Publicação aprovada tecnicamente em Code Review

O workflow [publicar-imagens.yml](../.github/workflows/publicar-imagens.yml)
é separado do CI. O job obrigatório `build-test`, nome **Build e testes**, e seu
workflow `CI` permanecem integralmente preservados. A alternativa de adicionar
publicação via `needs` no CI reduziria a validação entre workflows, mas alteraria
o pipeline aprovado e misturaria permissões de publicação com sua manutenção.
O workflow separado mantém essa responsabilidade isolada, ao custo de validar
explicitamente evento, origem e ancestralidade. Não há deploy.

### Autorização e permissões

O único gatilho é `workflow_run`, conclusão do workflow `CI`, filtrado por
`main`. Além do filtro, o job de autorização exige sucesso, evento original
`push`, branch `main` e `head_repository.full_name` exatamente
`Lildtz/duplicata-escritural-financiamento`. Nenhum PR, fork ou execução manual
do CI autoriza publicação. Não há `pull_request_target` nem gatilho manual de CD.

O job sem escrita obtém somente código da `main` confiável, sem persistir
credenciais, e executa os testes das guardas. O script
[publicacao.py](../.github/scripts/publicacao.py) revalida repositório executor,
repositório do evento, ação/status concluídos, workflow `CI` e caminho
`.github/workflows/ci.yml`, origem, branch e SHA hexadecimal completo. Em seguida,
`git merge-base --is-ancestor <SHA> refs/remotes/origin/main`, com histórico
completo, rejeita SHAs inexistentes ou fora do histórico da `main`. Um nome de
branch isolado não concede confiança.

O job de autorização recebe `contents: read` e `actions: read`. Pela API,
confirma que a execução e a tentativa do evento pertencem ao mesmo
repositório e SHA e que o check **Build e testes** dessa tentativa passou.
O job dependente, em matriz para Banco DUP, API e Worker da Signatária, recebe também
`packages: write`. Ele faz checkout do **SHA exato aprovado**, revalida
evento e ancestralidade e confere HEAD antes de autenticar. Checkout e
upload-artifact estão fixados pelos mesmos SHAs completos usados no CI.

O `GITHUB_TOKEN` efêmero é enviado ao `docker login` por stdin e ao cliente de
consulta por variável, nunca por argumento, build arg, label ou artefato.
O login fica em diretório temporário próprio e há logout mesmo em falha.
As consultas do GHCR rejeitam redirecionamentos. Para baixar o ZIP, o
token de leitura segue apenas para a API do GitHub. O download segue a
URL HTTPS temporária sem o cabeçalho de autorização. Os comandos
Git e Docker da rotina Python recebem listas de argumentos.

Para uma tag ausente, a publicação localiza pelo nome exato e baixa pelo ID
o único artefato da aplicação para o SHA, a execução e a tentativa autorizada.
Confere associação ao repositório e à origem, validade, SHA-256 do ZIP,
arquivos regulares esperados e identidade declarada em `origem.json`.
O digest do JDK precisa coincidir com o Dockerfile do checkout e o SHA-256
do JAR precisa coincidir com o manifesto. Só `app.jar` entra no contexto
de empacotamento. [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

A publicação executa em runners efêmeros Ubuntu 24.04. A concorrência
é serializada por SHA entre execuções deste workflow,
com `cancel-in-progress: false`; os jobs de aplicações distintas podem executar
em paralelo. A confiança continua dependendo da proteção/revisão da `main` e
dos mantenedores que podem alterar o workflow.

### Imagens, tags e labels

| Aplicação | Nome da imagem |
|---|---|
| Banco DUP | `ghcr.io/lildtz/duplicata-escritural-financiamento-api` |
| Signatária | `ghcr.io/lildtz/duplicata-escritural-signataria-api` |

Única tag: `sha-<SHA Git completo de 40 caracteres>`. Não há `latest`, tag de
branch ou tag semântica automática. Releases exigirão estratégia própria futura.
O SHA identifica o código; o **digest OCI retornado e verificado no GHCR**
identifica o manifesto efetivamente publicado.

O Buildx empacota o JAR verificado em `linux/amd64` com os Dockerfiles da 4.5.1.
O workflow usa `--build-context build=<diretório do JAR>` para substituir o
estágio de compilação e usa esse diretório também como contexto principal.
Uma tentativa de compilar falha por ausência do Wrapper e das fontes.
As instruções de build executam com `--network=none`. O workflow confere o
hash de `/app/app.jar` antes do scan. `--provenance=false --sbom=false`
mantém o manifesto de plataforma única. Os builds Docker locais continuam
a usar o estágio Gradle e o contexto do código-fonte.

Labels externas ao Dockerfile: `org.opencontainers.image.source` com a URL do
repositório, `org.opencontainers.image.revision` com o SHA e
`org.opencontainers.image.created` com a data do commit em RFC 3339. A data do
commit é uma referência estável de criação da versão, não o horário efetivo do
build. Plataforma, labels e usuário `10001:10001` são verificados antes do scan.
Configuração, tokens e profiles continuam externos à imagem.

### Reexecução idempotente e recuperação parcial

Antes do build, uma consulta autenticada à API de distribuição do GHCR verifica
a tag. **Somente HTTP 404 com NAME_UNKNOWN/MANIFEST_UNKNOWN significa ausência.**
Erros de autenticação, permissão, timeout, rate limit ou respostas incompatíveis
falham fechados. O corpo do manifesto é conferido contra Docker-Content-Digest.

Se a tag existe, baixa-se **por digest** e verifica-se plataforma, usuário e
labels de origem/revisão/data; depois, o mesmo artefato é analisado novamente.
Não se recompila nem se sobrescreve a tag. Labels/plataforma incompatíveis
interrompem a execução, exigindo investigação. Labels não constituem assinatura
nem prova criptográfica de autoria; pressupõem controle dos escritores do pacote.

Se ausente, o fluxo empacota o bootJAR aprovado e analisa a imagem. Antes do push,
consulta a tag de novo e aborta caso tenha aparecido. Após o push, compara o
digest de configuração remoto com o hash da configuração contida no archive
exato enviado ao scanner. Uma nova consulta confirma o digest antes de registrá-lo.
Rebuilds futuros podem produzir digests diferentes; a tag de SHA existente
permanece vinculada ao artefato original, sem atualização silenciosa de bases.

Os dois pacotes não formam uma transação. Se somente uma imagem for publicada,
uma reexecução autorizada do workflow para a mesma CI e o mesmo SHA verifica e
reutiliza a imagem publicada e tenta publicar somente a ausente. A mesma
recuperação se aplica a timeout após push aceito ou falha no registro de
evidência. Cada reexecução exige autorização específica conforme o
[AGENTS.md](../AGENTS.md#escopo-autonomia-e-autorizações). Um erro transitório
não apaga tags ou pacotes.

Para a imagem ausente, a recuperação fica vinculada ao artefato da
tentativa original da CI durante os sete dias de retenção. Artefato
ausente, expirado, indisponível ou divergente bloqueia o push dessa
imagem. Reexecutar a CI para recuperar artefatos expirados exige
autorização específica. A publicação retomada consome o artefato da
nova tentativa elegível pelo evento próprio dessa tentativa.

Limite: GHCR não oferece nesta implementação criação condicional atômica de
tag. A concorrência protege execuções deste workflow, mas outro escritor com
privilégios pode disputar o intervalo consulta/push. As tags `sha-*` devem ser
escritas exclusivamente por este fluxo; não se promete imutabilidade contra
administradores ou outros processos. Remediações de uma imagem já publicada
exigem um novo commit e nova tag, nunca mover a anterior.

Por imagem, o resumo e o JSON `*-publicacao.json` registram nome, SHA, tag,
plataforma, digest e URL da execução responsável. Para uma imagem nova,
`bootjarCi` registra execução, tentativa, ID e digest do artefato, hash
do JAR e digest do JDK. Para uma tag existente, `reutilizada` confirma
a verificação do digest sem atribuir a origem a uma tentativa posterior.
O relatório de vulnerabilidades
e registro são preservados por sete dias, sem credenciais. Falha anterior ao
registro pode deixar apenas o relatório; o digest da tag é recuperado na
reexecução. A primeira publicação pode criar pacote privado conforme o padrão
do GitHub; este workflow não altera visibilidade ou permissões do registry.

### Vulnerabilidades e atualização das bases

Trivy **0.76.2**, ferramenta dedicada necessária para inspecionar SO e bibliotecas
Java dentro do bootJar, executa em container fixado por digest. Não se adicionou
dependência Java ou serviço permanente. O scanner recebe somente um archive
somente leitura e um diretório de relatório/cache temporário, sem socket Docker,
token ou configuração de login. Seu custo inclui download da imagem e dos bancos
de vulnerabilidades/identificação Java; os bancos são atualizados no runner,
sem cache compartilhado com PRs.

O JSON mantém todas as severidades, versões instaladas e correções conhecidas.
A guarda exige resultados de SO e dependências do runtime Java. Qualquer
**CRITICAL bloqueia publicação**, inclusive sem correção disponível; falha ou
relatório incompleto também bloqueia. HIGH e demais severidades são reportadas
para revisão; isso não equivale à aprovação automática de risco de produção.
Não há lista de exceções ou ignore de CVEs introduzido nesta etapa.

#### Manutenção preventiva e tratamento de vulnerabilidades

- O mantenedor revisa mensalmente e antes de promover uma imagem os boletins
  dos fornecedores, o suporte das versões e os inventários por digest e
  plataforma. Na triagem, registra pacote, versão, fonte, severidade, evidência
  de exploração, alcance no runtime ou no build e disponibilidade de correção.
  Uma tag republicada motiva a conferência do manifesto e do SBOM. O pin fica
  fixo até a revisão da mudança.
- Exploração conhecida e achados críticos ou altos com caminho alcançável têm
  triagem imediata. Priorize a atualização focada quando houver correção.
  Enquanto ela estiver indisponível, reduza a exposição ou suspenda a promoção
  conforme o risco. Para risco residual aceitável, registre a decisão explícita
  do mantenedor por CVE, digest e ambiente, com evidências, controles efetivos,
  responsável, revisão, expiração e gatilhos de reavaliação. Trate achados médios
  e baixos na janela de manutenção, antecipando quando a exposição justificar.
- Preserve os relatórios brutos e a guarda de publicação. Registre divergências
  entre scanner e fornecedor com as fontes e versões verificadas. Reuse
  evidências do mesmo digest. Um scan adicional se justifica quando a imagem
  muda ou uma decisão depende de informação ausente nos relatórios existentes.
- Atualize somente os pins ou dependências que resolvem o risco em análise.
  Para uma base Temurin, confira o manifesto por plataforma e os pacotes do
  SBOM, inclusive as correções anteriores, e valide na CI e no empacotamento
  do [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md).
  Use o Trivy da publicação e smoke tests proporcionais ao impacto. O mantenedor
  acompanha manualmente a CI e o GHCR.

#### Atualização Temurin para a CVE-2026-136270

A candidata local baseada em `05187ef` usa Temurin `21.0.13.1+2` em Ubuntu
24.04 Noble. O digest do JDK coincide nos três Dockerfiles e na CI de entrega.
Os pins referenciam os índices OCI oficiais. O SBOM do manifesto `linux/amd64`
de cada base registra `libc-bin`, `libc6` e `locales` em `2.39-0ubuntu8.13`,
a versão corrigida para Noble. [Temurin](https://hub.docker.com/_/eclipse-temurin/tags?name=21.0.13.1_2) ·
[Ubuntu USN-9730-1](https://ubuntu.com/security/notices/USN-9730-1)

| Base | Digest do índice OCI |
| --- | --- |
| JDK `21.0.13.1_2-jdk-noble` | `sha256:a14f6874e06bff96fbb3eba067a30fdb3581cf6ec59e1666b0e32b8635242138` |
| JRE `21.0.13.1_2-jre-noble` | `sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25` |

Em 16/12/2026, o Trivy 0.76.2 confirmou nos três empacotamentos locais os
pacotes atualizados, a remoção da CVE e zero `CRITICAL`. A comparação por
CVE e pacote com os relatórios da última publicação da `main` encontrou
zero achados novos e nenhuma mudança de severidade. Restaram três achados
`HIGH` Java no Worker. O ensaio usou bootJARs compilados localmente e reproduziu
o empacotamento do ADR 0011. [Relatórios de referência](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49867218584#artifacts)

O build Gradle local inicial com o JDK fixado executou 1.138 casos. Um teste
vertical da jornada RDE expirou no primeiro POST de Escrituração Manual. O
cliente tinha prazo de cinco segundos. O JUnit preservou a exceção, sem logs
da Signatária que permitissem identificar a causa ou o resultado do comando.
A execução complementar com o mesmo JDK aprovou esse cenário isoladamente
e os 39 casos do Worker. Os relatórios cobrem 1.177 casos distintos, com ao
menos uma aprovação por caso. A reexecução isolada não reproduziu as
condições do build completo. O resultado original do build foi falha.

#### Correção temporária dos codecs Kafka do Worker

O Spring Boot `4.1.2` gerencia `spring-kafka:4.1.2` e
`kafka-clients:4.2.2`. O cliente traz LZ4 `1.11.2` e Snappy `1.1.10.7`
no runtime. O BOM `4.1.3` mantém esse cliente e não gerencia os codecs
diretamente. Por isso o Worker declara constraints `runtimeOnly` para
`at.yawk.lz4:lz4-java:1.11.4` e `org.xerial.snappy:snappy-java:1.1.10.9`.
Elas se aplicam às dependências transitivas do Worker e mantêm a correção
limitada ao executável que usa Kafka. [BOM 4.1.3](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.3/spring-boot-dependencies-4.1.3.pom) ·
[POM Kafka 4.2.2](https://repo.maven.apache.org/maven2/org/apache/kafka/kafka-clients/4.2.2/kafka-clients-4.2.2.pom) ·
[Achados do ADR 0007](adr/0007-topologia-operacional-api-worker.md#achados-high-adicionais-do-worker)

Remover as duas constraints quando um patch publicado do Boot `4.1.x`
resolver ambos os codecs para versões corrigidas. Na revisão de remoção,
confirmar sem as constraints a seleção em `runtimeClasspath` e
`testRuntimeClasspath` com `dependencyInsight`, as versões no bootJAR
e o resultado do Trivy. Reexecutar o piloto com PostgreSQL e Kafka reais,
incluindo o consumo de LZ4 e Snappy.

Na candidata local, `dependencyInsight` confirmou as duas versões corrigidas
no runtime do Worker e dos testes, e o bootJAR confirmou o empacotamento.
Os classpaths de runtime das duas APIs seguem sem Kafka ou os codecs.
Os 13 testes do piloto passaram com PostgreSQL 18 e Kafka 4.1.1, incluindo
um lote por codec, com persistência e confirmação de offset em ambos.
Com o piloto desabilitado e sem broker, a imagem do Worker concluiu a
Escrituração por varredura PostgreSQL e a Outbox permaneceu vazia.

O Trivy 0.76.2 confirmou a ausência dos três achados `HIGH` Java na
imagem candidata do Worker em 16/12/2026. Em comparação com a imagem
local do primeiro incremento, desapareceram também dois achados `MEDIUM`
e um `LOW` nos codecs. O scanner registrou zero `CRITICAL`, zero novos
achados e nenhuma mudança de severidade.

#### Hardening de segurança do PR 41

O [PR #41](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/41)
integrou a atualização das bases Temurin e as constraints do Worker no merge
`fbda59ad0796cc65d499a301ece9a2e69977e7ab`. O check **Build e testes** passou
na segunda tentativa da CI do PR, com 1.179 casos JUnit aprovados, e na
tentativa 1 da CI de push. Os três registros arquivados
da publicação vinculam os bootJARs a essa revisão e tentativa. Os relatórios
Trivy pós-merge registram `glibc` `2.39-0ubuntu8.13` nas três imagens e as
versões corrigidas de LZ4 e Snappy só no Worker. Os quatro achados originais
estão ausentes (`CVE-2026-136270`, `CVE-2026-106451`, `CVE-2026-108106` e
`CVE-2026-93451`). As três imagens tiveram zero achados `CRITICAL`.
[CI do PR, tentativa 2](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50007066139/attempts/2) ·
[CI de push](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50010984808/job/154160293757) ·
[Relatórios brutos e registros da publicação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50011660801#artifacts)

#### Triagem da CVE-2026-8926

O Trivy pós-merge registrou `LOW` em `curl` e `libcurl4t64` `8.5.0-2ubuntu10.16`
nas três imagens. A Canonical classifica Ubuntu 24.04 Noble como **não afetado**
e o projeto curl situa a introdução da falha em `8.11.1`. A vulnerabilidade depende
do uso de credenciais de `.netrc` em uma combinação específica de URL e usuário.
O achado é **não aplicável aos pacotes Noble inventariados**. O registro de
triagem mantém a divergência visível nos relatórios originais.
[Canonical](https://ubuntu.com/security/CVE-2026-8926) ·
[USN-8487-1](https://ubuntu.com/security/notices/USN-8487-1) ·
[Aviso do projeto curl](https://curl.se/docs/CVE-2026-8926.html)

#### Aceite temporário proposto da CVE-2026-150246

O Trivy pós-merge marcou `login` e `passwd` como `HIGH`, ambos na versão
`1:4.13+dfsg1-4ubuntu3.2` de `shadow`. A Canonical publicou a correção Noble
`1:4.13+dfsg1-4ubuntu3.4`. Em 17/12/2026, os SBOMs oficiais dos manifestos
Temurin Noble `linux/amd64` ainda registravam a versão anterior à correção
para JDK e JRE. A decisão de Architecture Review é atualizar os pins após
confirmar a versão corrigida nos SBOMs oficiais.
[USN-9867-1](https://ubuntu.com/security/notices/USN-9867-1) ·
[Eclipse Temurin](https://hub.docker.com/_/eclipse-temurin)

A escalada é local e depende de um processo privilegiado que encaminhe entrada
controlada a um utilitário de `shadow`. O AccountsService, gatilho conhecido,
está ausente dos inventários. Os relatórios das três imagens confirmam
`10001:10001` e `java -jar /app/app.jar` como entrypoint. Os comandos
arquivados dos ensaios locais usaram esse usuário e entrypoint, sem modo
privilegiado, capabilities adicionadas ou mounts do host nas aplicações.
Os contêineres dos ensaios foram removidos e a consulta ao Docker local em
17/12/2026 encontrou zero instâncias correspondentes. A configuração efetiva
dos ambientes propostos segue **pendente de comprovação**.
[Análise da Red Hat](https://access.redhat.com/security/cve/cve-2026-150246)

| Imagem | Digest OCI registrado na publicação | Ambiente elegível para a proposta |
| --- | --- | --- |
| Banco DUP API | `sha256:aa9de6c070da2cf749f1fb79d47921ef87f2a109d5b9edcc95dabfff26ee67a4` | Local ou teste controlado, identificado individualmente |
| Signatária API | `sha256:53ed9ba2f2ecef9ebc28f0358bbe07f023ac91fe9d96b6fb188cdf5f26968dcb` | Local ou teste controlado, identificado individualmente |
| Signatária Worker | `sha256:74861bf6dc1a35958c98ecab3363d8cfb652c1d2b0ea40c6e4d3561ee633d879` | Local ou teste controlado, identificado individualmente |

**Decisão pendente de aprovação explícita do mantenedor.** Antes de aprovar
cada combinação, identificar o ambiente e vincular o contêiner ao digest OCI.
Registrar evidência da configuração efetiva e do processo em execução com
UID/GID `10001:10001`, entrypoint Java, modo não privilegiado, sem capabilities
adicionadas, sem mounts sensíveis do host (incluindo o socket Docker) e sem
AccountsService ou outro processo privilegiado que possa invocar os utilitários
afetados com entrada controlada. Uma inspeção restrita a esses dados dispensa
build, scan e coleta de credenciais. O mantenedor é o responsável pelo aceite,
com revisão em **24/12/2026** e expiração em **31/12/2026**. Reavaliar antes
desses prazos se surgir base corrigida, evidência de exploração ou mudança nos
controles. Novo digest ou ambiente requer decisão própria. A proposta cobre
apenas uso local ou de teste controlado.

### Validação sem publicação

```powershell
python -B -m unittest discover -s .github/scripts -p 'test_*.py' -v
docker run --rm --network none --mount "type=bind,source=${PWD},target=/repo,readonly" -w /repo rhysd/actionlint:1.7.12 -color
git diff --check
```

Os testes usam um repositório Git temporário para ancestralidade e respostas
simuladas de API, registry e Docker. `actionlint` valida YAML, expressões e shell.
Para repetir o empacotamento local, prepare um diretório com o
`app.jar` verificado e defina `APP`, `SOURCE_SHA`, `CREATED` e `IMAGE`.
Use esse diretório como contexto principal e como contexto nomeado `build`
no comando Buildx do workflow, mantendo `--load`.

O workflow de publicação recebe `workflow_run` a partir da branch padrão.
A publicação do PR #35 confirmou o consumo remoto após uma CI elegível
de push na `main`.

### Aceite operacional do ADR 0011

O [PR #34](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/34)
integrou a produção dos artefatos em `5330b9a`. A CI de push arquivou os
bootJARs do Banco DUP (`16919574771`) e da Signatária (`16920519009`) na
tentativa 1. A publicação desse merge ainda usou o caminho com Gradle no Docker.
[CI de push](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49627751353) ·
[Publicação com recompilação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49628857979)

O [PR #35](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/35)
integrou o consumo em `eef63da`. A tentativa 1 da publicação `49637730870`
usou os artefatos da tentativa 1 da CI `49636638656`. Os jobs verificaram
a origem, o ZIP e o JAR, conferiram o JAR empacotado e passaram pela guarda
do Trivy para SO e dependências Java. A publicação registrou `reutilizada: false`
para as duas imagens novas. [CI de push](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49636638656) ·
[Publicação com os bootJARs verificados](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49637730870)

As imagens usam a tag `sha-eef63dafb143853de4920bc1af5a1684df3c0696`.
Os manifestos e as configurações consultados no GHCR conferiram com os
registros da publicação. O SHA-256 de `/app/app.jar` extraído da camada
publicada conferiu com o bootJAR da CI para cada aplicação.

| Imagem | ID do artefato da CI | SHA-256 do JAR | Digest OCI confirmado no GHCR |
| --- | --- | --- | --- |
| `ghcr.io/lildtz/duplicata-escritural-financiamento-api` | `16926480603` | `30b1f068c244fbbba61ade28b27182dce15e02d1ba82ce30c84754f43dbe9cb6` | `sha256:3da62d84abb07c8b724854842fe031e484717a3bc1bb542a60f49ed91edb9eb2` |
| `ghcr.io/lildtz/duplicata-escritural-signataria-api` | `16926545569` | `112d29070ab3de026aaa08fd105a2c482b94a868f11d377fc7af1f46737cdd0f` | `sha256:b259c87f86d2f9d0f47ba5f47814628b17e005625d4ce50d5dbde7286bc406aa` |

Os registros de publicação do Banco DUP (`16924939151`) e da Signatária
(`16927245025`) guardaram também o SHA-256 do ZIP e o digest comum do JDK
`sha256:06c1f157dacf6b68198bd9a4186dd4c34ef24e65d7bbbe2a0cf8e62571ad38c9`.
A retenção dos artefatos e registros é de sete dias.

| Aplicação | Buildx com recompilação, PR #34 | Empacotamento com bootJAR da CI, PR #35 |
| --- | --- | --- |
| Banco DUP | ~55 s | ~6 s |
| Signatária | ~58 s | ~8 s |

Os tempos aproximados vêm dos logs e dos horários das etapas no GitHub
Actions. A comparação cobre o Buildx em duas execuções observadas, com o
download e a verificação do bootJAR, o scan e o push em etapas próprias na
publicação nova. O workflow novo levou cerca de 1 min 34 s do início até o
término do último job. Gradle e a resolução Maven ficaram na CI.
[Jobs com recompilação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49628857979) ·
[Jobs com bootJAR da CI](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49637730870)

O mantenedor aprovou o aceite operacional. O deployment remoto permanece
postergado. [Encerramento do ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md#encerramento-e-aceite-operacional)

### Evidências locais da 4.5.2 — execução 1, antes da remediação, 18/11/2026

Este registro preserva a primeira execução e o bloqueio então identificado.
Os resultados posteriores da remediação estão na execução 2 abaixo.

Branch `feat/4.5-cd`, HEAD preservado em `49c4c51cb9dfc12f50830d01167a77678ead53c7`,
base `42be1338`. Índice/árvore inicialmente limpos. Nenhum commit, push, PR,
pacote GHCR ou deploy foi criado. Dockerfiles, `.dockerignore`, CI obrigatório,
fontes, Gradle e Composes permanecem idênticos ao commit aprovado.

- YAML, expressões e shell dos dois workflows aprovados no **actionlint 1.7.12**.
- **20 testes Python aprovados**, incluindo sucesso de CI de push confiável,
  ancestral antigo da `main`, e rejeições de PR, falha/cancelamento/skipped,
  fork, outro workflow, outro gatilho, branch não confiável, SHA inválido,
  inexistente ou fora da `main`. Há testes de timeout/401/403/429/500, 404
  conhecido, digest corrompido, plataforma/labels/usuário incompatíveis,
  tag concorrente, reuso sem push e recuperação após resposta de push perdida.
- Os builds locais usaram o mesmo comando Buildx do workflow com `--load`,
  `linux/amd64`, tag `sha-49c4c51cb9dfc12f50830d01167a77678ead53c7` e labels OCI.
  Ambos passaram reutilizando as camadas de build já validadas na 4.5.1;
  plataforma, usuário e labels foram conferidos com o próprio script do fluxo.
  Os manifestos **locais**, não digests retornados pelo GHCR, foram
  `sha256:4789991873ea47e9bb6952400bc02d2fb7bd31d93051286c18ada74514beaf4b`
  e `sha256:10483c4b884c01ea4b976e9a5fdc26d0a34c63e979c5aaf2b1068f2aacf56307`.
- O campo `containerimage.config.digest` não apareceu nos metadados locais do
  Buildx 0.37.0. Por isso, a conferência pós-push usa o hash do blob de configuração
  dentro de `docker image save`, lido sem extração. O formato foi validado com
  archive real e fixture; não depende desse campo opcional do Buildx.
- Trivy 0.76.2 analisou os archives das duas imagens, detectando Ubuntu 24.04,
  136 pacotes do SO e as bibliotecas JAR. DB de CVEs atualizada em
  `2026-11-18T07:15:21Z`; DB Java em `2026-11-18T00:58:01Z`. O primeiro scan
  excedeu o timeout padrão durante download/preparação; repetição com **15min**
  passou, e esse timeout está no workflow. Download inicial: aproximadamente
  134 MiB para CVEs e 955 MiB para identificação Java. Não há cache de PR.
- Não se repetiu a suíte Gradle: aplicações, dependências e build scripts não
  mudaram. Permanecem as evidências de 324 testes Gradle, seis PromQL e smoke
  tests da 4.5.1. Esta etapa valida o pipeline localmente, sem atestar execução
  do workflow no GitHub ou comportamento real de autenticação/push no GHCR.

**Resultado de segurança: publicação bloqueada até avaliação dos achados.**
A guarda real retornou **exit 1 para ambas as imagens**, sem executar publicação.

| Imagem | CRITICAL | HIGH | MEDIUM | LOW |
|---|---:|---:|---:|---:|
| Banco DUP | 4 | 5 | 49 | 13 |
| Signatária | 4 | 10 | 51 | 13 |

Em ambas, os pacotes do SO contabilizaram 46 MEDIUM e 13 LOW, sem HIGH/CRITICAL
detectados nesse recorte. Isso não prova ausência geral de CVEs na base/JRE:
o scan depende de catálogo/identificação de pacotes e não substitui boletins
Temurin, triagem de aplicabilidade ou revisão de configurações.

Achados CRITICAL/HIGH do runtime (versões corrigidas indicadas pelo scanner na
mesma linha; não são uma recomendação de atualização automática do BOM):

| CVE | Severidade Trivy | Componente / versão instalada | Correção indicada | Imagens |
|---|---|---|---|---|
| CVE-2026-65182 | CRITICAL | tomcat-embed-core 11.0.24 | 11.0.25 | Ambas |
| CVE-2026-65637 | CRITICAL | tomcat-embed-core 11.0.24 | 11.0.25 | Ambas |
| CVE-2026-65905 | CRITICAL | tomcat-embed-core 11.0.24 | 11.0.25 | Ambas |
| CVE-2026-68525 | CRITICAL | tomcat-embed-core 11.0.24 | 11.0.25 | Ambas |
| CVE-2026-89407 | HIGH | tools.jackson.core:jackson-core 3.1.5 | 3.1.7 | Ambas |
| CVE-2026-89425 | HIGH | tools.jackson.core:jackson-core 3.1.5 | 3.1.7 | Ambas |
| CVE-2026-68497 | HIGH | tools.jackson.core:jackson-databind 3.1.5 | 3.1.6 | Ambas |
| CVE-2026-91776 | HIGH | tools.jackson.core:jackson-databind 3.1.5 | 3.1.7 | Ambas |
| CVE-2026-91777 | HIGH | tools.jackson.core:jackson-databind 3.1.5 | 3.1.7 | Ambas |
| CVE-2026-89407 | HIGH | com.fasterxml.jackson.core:jackson-core 2.21.5 | 2.21.7 | Signatária |
| CVE-2026-89425 | HIGH | com.fasterxml.jackson.core:jackson-core 2.21.5 | 2.21.7 | Signatária |
| CVE-2026-68497 | HIGH | com.fasterxml.jackson.core:jackson-databind 2.21.5 | 2.21.6 | Signatária |
| CVE-2026-91776 | HIGH | com.fasterxml.jackson.core:jackson-databind 2.21.5 | 2.21.7 | Signatária |
| CVE-2026-91777 | HIGH | com.fasterxml.jackson.core:jackson-databind 2.21.5 | 2.21.7 | Signatária |

O [boletim Apache Tomcat](https://tomcat.apache.org/security-11.html) confirma os
quatro CVEs e a correção em 11.0.25, com severidades próprias distintas:
Important para 65182, Moderate para 65637, Low para 65905/68525. Os cenários
envolvem constraints do container, HTTP/2/SNI, DIGEST e FORM, respectivamente.
Isso exige triagem de aplicabilidade; não se afirmou exploração nesta aplicação
e não se criou exceção à guarda CRITICAL. Os mantenedores também publicam os
advisories [Jackson core](https://github.com/FasterXML/jackson-core/security/advisories/GHSA-p6pp-m3f8-5c89)
e [databind](https://github.com/FasterXML/jackson-databind/security/advisories/GHSA-WV8Q-QHHJ-9H54).

Os JSONs completos, incluindo MEDIUM/LOW, versões afetadas e correções, ficaram
em `.gradle/cd452/analise/*-vulnerabilidades.json`, ignorados pelo Git. Somente o
resumo dos achados é documentação versionável. Não houve atualização incidental
de Spring Boot/Tomcat/Jackson ou das bases; avaliar correção compatível em mudança
deliberada e repetir o scan antes de aprovar publicação.

Referências de segurança do desenho: [workflow_run](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_run),
[uso seguro de Actions](https://docs.github.com/en/actions/reference/security/secure-use),
[GHCR](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)
e [API de distribuição](https://distribution.github.io/distribution/spec/api/).

### Remediação — execução 2, 18/11/2026

**Resultado local: CRITICAL e HIGH eliminadas dos dois relatórios; guarda
aprovada, incremento ainda em revisão.** Nenhum commit ou publicação remota.
Os arquivos/imagens/relatórios da execução 1 foram preservados. No início desta
execução, os três arquivos novos do pipeline já estavam staged com o conteúdo
revisado; esse índice foi preservado, sem adicionar as alterações de remediação.

O [anúncio oficial de 23/10/2026](https://spring.io/blog/2026/10/23/spring-boot-4-1-2-available-now/)
e as [notas do Boot 4.1.2](https://github.com/spring-projects/spring-boot/releases/tag/v4.1.2)
confirmam Tomcat 11.0.27, Jackson BOM 3.1.7 e Jackson 2 BOM 2.21.7.
A [compatibilidade oficial](https://docs.spring.io/spring-boot/system-requirements.html)
inclui Java 21 e Gradle 9. Preferiu-se a atualização coordenada do BOM a overrides
individuais. A única alteração declarativa de dependências é a versão do plugin
Boot no `build.gradle.kts` raiz, de 4.1.1 para 4.1.2. As atualizações transitivas
coordenadas pelo BOM fazem parte desse patch; não se editaram outras versões,
declarações de dependência, configurações, APIs ou regras de domínio.

| Componente | Antes | Resolvido e incorporado após a atualização |
|---|---|---|
| Spring Boot | 4.1.1 | 4.1.2 nas duas aplicações |
| tomcat-embed-core | 11.0.24 | 11.0.27 nas duas aplicações |
| tools.jackson.core:jackson-core/databind | 3.1.5 | 3.1.7 nas duas aplicações |
| com.fasterxml.jackson.core:jackson-core/databind | 2.21.5 | 2.21.7 na Signatária |

Os `dependencyInsight --configuration runtimeClasspath --dependency tomcat-embed-core`
e `--dependency jackson` foram executados em cada subprojeto. Depois, foram
inspecionados os manifests e `BOOT-INF/lib` dos bootJars do build Gradle e das
imagens finais. A tabela reflete os artefatos efetivos, sem depender apenas do
texto da configuração. Os JARs do Banco DUP não incluem Jackson 2.

Regressão completa:

```powershell
.\gradlew.bat -I .gradle/cd452-remediacao/verificacao.init.gradle clean build --no-daemon --console=plain
```

O init script temporário isola saídas em `.gradle/cd452-remediacao/build/<projeto>`,
preservando os JARs em uso e os resultados anteriores. **BUILD SUCCESSFUL em
12min24s: 324/324 testes**, 125 do Banco DUP e 199 da Signatária, zero falhas,
erros ou ignorados. Inclui os dez verticais, HTTP de segurança/autenticação,
observabilidade, persistência e migrations. Quantidade Java inalterada.
Houve avisos CDS e de conexões JDBC já fechadas no encerramento dos contextos
com bancos descartáveis; não houve falhas de teste. Os **seis testes PromQL**
e o **actionlint 1.7.12** também passaram. O CI obrigatório não foi modificado.

As imagens foram reconstruídas com os Dockerfiles e bases fixadas originais,
`--platform linux/amd64 --load --provenance=false --sbom=false`, em tags locais
`:4.5.2-remediacao`. A label revision usa o HEAD com sufixo `-dirty`, pois a
remediação ainda não foi versionada; esses artefatos não são apresentados como
imagens de um SHA aprovado na `main`. Etapas Gradle dos builds frios:
**9min16s / 10min21s**. Nenhuma imagem aprovada foi sobrescrita ou excluída.

As duas imagens confirmaram Temurin **21.0.13+9**, UID/GID **10001:10001**,
linux/amd64, JAR somente leitura, sem JDK/Gradle ou credenciais no ambiente da
imagem. O contexto exportado manteve **77 arquivos permitidos**, sem privados.
Quatro startups, duas aplicações × perfis default/local, retornaram health
HTTP 200/UP. Endpoints sensíveis permaneceram bloqueados; metrics local da
Signatária exigiu Bearer e OpenAPI local retornou 200. Quatro SIGTERMs tiveram
graceful shutdown completo, exit 143 e OOM=false. Somente portas loopback;
PostgreSQL existente com banco isolado da prova, removido ao final, sem remover
volumes ou dados anteriores. Não se repetiu fluxo financeiro completo pelos
containers; os dez testes verticais exercitaram o fluxo real em JVMs separadas.

Trivy **0.76.2**, mesmo digest e bancos válidos de 18/11 da execução anterior,
analisou os archives completos das duas imagens. A guarda retornou **exit 0**
em ambas, com inventários Java de **89 / 135 pacotes**. Nenhum ignore de CVE,
`--ignore-unfixed`, filtro de severidade ou exceção foi introduzido.

| Imagem / execução | CRITICAL | HIGH | MEDIUM | LOW |
|---|---:|---:|---:|---:|
| Banco DUP — antes, 11:12 UTC | 4 | 5 | 49 | 13 |
| Banco DUP — depois, 12:28 UTC | 0 | 0 | 47 | 13 |
| Signatária — antes, 11:13 UTC | 4 | 10 | 51 | 13 |
| Signatária — depois, 12:29 UTC | 0 | 0 | 47 | 13 |

Os nove IDs distintos CRITICAL/HIGH listados na execução 1 não aparecem nos
novos relatórios. Não há outras CRITICAL ou HIGH detectadas. As 46 MEDIUM/13 LOW
de pacotes Ubuntu permanecem; no runtime Java resta **CVE-2026-118259 (MEDIUM)**,
OpenTelemetry API **1.62.0**, correção indicada **1.67.0**. O
[advisory oficial OpenTelemetry](https://github.com/open-telemetry/opentelemetry-java/security/advisories/GHSA-ccrj-gw8r-854m)
descreve custo de CPU excessivo ao extrair `tracestate` W3C malformado. Como o
projeto usa propagação W3C, o risco não foi descartado como irrelevante; exige
avaliação de ingresso, limites de headers e atualização compatível futura.
Não se criou override adicional ou aceite de risco de produção nesta execução.

Robustez pontual: a guarda anterior aceitava qualquer `lang-pkgs`, inclusive
um relatório de npm sem Java. Agora exige `Class=lang-pkgs`, `Type=jar` e
inventário `Packages` não vazio, além da análise de SO. **23 testes Python
passaram: os 20 originais preservados e três novos**, cobrindo npm sem Java,
JAR sem inventário, relatório vazio/ausente/inválido e relatório Java sem CVEs.
Teste real com archive inexistente produziu falha do scanner, **exit 1**.
O workflow não usa `continue-on-error`; a etapa de publicação conserva o
[`success()` implícito do GitHub](https://docs.github.com/en/actions/reference/workflows-and-actions/expressions#status-check-functions),
portanto não executa após falha do scan ou da guarda. Sua estrutura foi preservada.

O limite de **30min** do job foi mantido: build frio observado de até 10min21s,
download/preparação inicial das DBs de aproximadamente 10min na execução 1 e
análise/exportação na ordem de minutos cabem no orçamento, com margem restante.
O timeout específico do scanner continua 15min. Não é garantia sob qualquer
latência; medir a primeira execução remota antes de ajustar limites, mantendo
falha fechada em timeout. Não houve defeito que justificasse reestruturar o job.

Evidências desta execução, ignoradas pelo Git: `.gradle/cd452-remediacao/`, com
`dependencyInsight.txt`, `versoes-bootjar-imagens.json`, `testes-junit.json`,
`comparacao-scans.json`, `scanner-negativo.txt` e `analise/*-vulnerabilidades.json`.
Os resultados anteriores permanecem em `.gradle/cd452/`. Sem publicação no GHCR,
sem execução remota aprovada e sem início da 4.5.3. O patch está pronto para
novo Code Review naquele encerramento; o aceite técnico posterior está registrado
abaixo. Naquele encerramento, a publicação ainda aguardava autorização.

### Aceite técnico após a remediação

O **Code Review final da 4.5.2 foi aprovado**, incluindo o patch completo e a
remediação coordenada com Spring Boot 4.1.2. Os **23 testes Python também foram
executados independentemente pelo responsável e passaram**. O aceite preserva
as evidências locais anteriores: **324 testes Gradle, seis PromQL, 23 Python,
dois builds Docker e smoke tests aprovados**, com health, segurança e graceful
shutdown verificados. Os dois scans Trivy não detectaram CRITICAL/HIGH após a
remediação; **47 MEDIUM e 13 LOW por imagem permanecem reportadas**.

**CVE-2026-118259 em OpenTelemetry continua pendente de avaliação para eventual
implantação**, sem aceite automático de risco de produção. A aprovação daquela
revisão autorizou somente o registro documental e um único commit local da
4.5.2. Naquele momento, a publicação e o funcionamento do workflow no GitHub
e no GHCR ainda aguardavam validação. O aceite foi registrado sem repetir
builds ou testes. A validação remota ocorreu depois da integração à `main`,
conforme registrado no resumo.

## Ensaio local de empacotamento do ADR 0007

Os três bootJARs de `e112b88f639b8a4cf632a3c72af3d579a9e204f7` foram
empacotados em Linux/amd64 com os Dockerfiles e o contexto `build` externo,
com rede de build desabilitada. A guarda conferiu a plataforma, o usuário
`10001:10001`, os labels de origem, revisão e data e o SHA-256 de
`/app/app.jar` para cada imagem. O ensaio usou ZIPs locais com identidade
simulada de execução e rejeitou divergências de aplicação, tentativa e
revisão. As guardas de CI e GHCR já verificadas no ADR 0011 permanecem
obrigatórias na publicação real.

| Aplicação | Digest do manifesto local | SHA-256 do bootJAR |
| --- | --- | --- |
| Banco DUP API | `sha256:899f65605915b8aed19209bf4686fc94c9c665828bb174df587962726beb12f7` | `623c5976ffb91a7d901490a236067873bdc7d5833ee18fc3cadee0a001763530` |
| Signatária API | `sha256:76393985b125c5a8b65c1fa1f00ec5f67f8de5ec538870dd60b9d85721344d45` | `f1f7e3298898b90652a3a79b449f4e9c32988983f0d7689e730d2fee7abdb9d2` |
| Signatária Worker | `sha256:911b9eaca26de0f5a2bbb943695e4cd5b2719ae15058d4645aed4e535f271a3b` | `ed8a62f671db4920d920d84ff1834aee01c77fa34227deecf7f3657b95b66396` |

Os digests acima referenciam apenas imagens locais do ensaio. O par para
promoção deve vir da mesma revisão e tentativa de CI autorizada. [ADR 0007](adr/0007-topologia-operacional-api-worker.md#ensaio-integrado-da-etapa-3) · [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

O Trivy 0.76.2 fixado no workflow analisou o Ubuntu 24.04 e o runtime Java
dos três archives, usando as bases baixadas em 16/12/2026. A guarda não
encontrou vulnerabilidades CRITICAL. As contagens HIGH/MEDIUM/LOW foram
3/206/15 no Banco DUP, 3/206/15 na Signatária API e 6/208/16 no Worker.
O scan local usou volume Linux após timeout na leitura do bind mount Windows.

## Publicação verificada do ADR 0007

O PR #37 integrou os executáveis independentes da Signatária na revisão
`46af3d89876ce2b8eba46e636f195296eb1dd01f`. A tentativa 1 da CI de push
`49818672114` passou no check **Build e testes**. A tentativa 1 do
workflow `49819960120` consumiu os três bootJARs desse mesmo SHA e
publicou as imagens em `ghcr.io/lildtz` com a tag
`sha-46af3d89876ce2b8eba46e636f195296eb1dd01f`. [PR #37](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/37) · [Merge](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/46af3d89876ce2b8eba46e636f195296eb1dd01f) · [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49818672114/job/153494774980) · [Publicação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49819960120)

| Imagem em `ghcr.io/lildtz` | Digest OCI confirmado | BootJAR da CI | Registro de publicação |
| --- | --- | --- | --- |
| `duplicata-escritural-financiamento-api` | `sha256:8a8e8ca714710fab17ad6197a11ad9a7c98b2c8be1d44fc7df44a0c3e8af4193` | [17007959639](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49818672114/artifacts/17007959639) | [17008724381](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49819960120/artifacts/17008724381) |
| `duplicata-escritural-signataria-api` | `sha256:f488471fb152a2b16e565fbce935a358fd3fa44bfec21f97ca8f75fb899aaca0` | [17009943046](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49818672114/artifacts/17009943046) | [17010487151](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49819960120/artifacts/17010487151) |
| `duplicata-escritural-signataria-worker` | `sha256:0b15d20d0224618be699ccba29d6fd3cba126b56a2936401568ff72ece3040c5` | [17009992982](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49818672114/artifacts/17009992982) | [17008564733](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49819960120/artifacts/17008564733) |

A conferência cruzou os IDs e digests dos artefatos de CI com os registros
de publicação e os manifestos e configurações servidos pelo GHCR. Os
registros contêm os hashes dos ZIPs e dos JARs e identificam o JDK fixado
pelo digest `sha256:06c1f157dacf6b68198bd9a4186dd4c34ef24e65d7bbbe2a0cf8e62571ad38c9`.
API e Worker da Signatária pertencem à mesma revisão e tentativa autorizada.
O aceite da publicação preserva as pendências `HIGH` do ensaio local.
[Encerramento do ADR 0007](adr/0007-topologia-operacional-api-worker.md#encerramento-e-aceite-operacional) · [Pendência de segurança](roadmap.md#eventos-e-consistência-distribuída)

## Paralelismo Gradle na CI

O incremento integrado pelo PR #39 acrescentou
`--parallel --max-workers=2` ao build completo do check **Build e testes**.
Cada tarefa `Test` continua usando um fork, com execução serial dentro da suíte.
O `clean`, o cache básico e a etapa PromQL continuam no workflow. Os dois
`bootJar` da Signatária são pré-requisitos da suíte vertical do Banco DUP.
A preparação e publicação dos três bootJARs seguem os ADRs [0007](adr/0007-topologia-operacional-api-worker.md)
e [0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md).

As suítes criam instâncias próprias de PostgreSQL no Testcontainers. A fixture
vertical compartilha seu banco apenas entre os processos que ela inicia. O
Worker usa um broker Kafka próprio com endereço fornecido pelo Testcontainers.
Os serviços HTTP e o receptor OTLP usam portas efêmeras. Os JARs da Signatária
são entradas da fixture, e arquivos temporários ficam separados por teste. Os
testes de recusa de conexão e de rotas de métricas têm uma janela residual de
reuso de porta entre o fechamento do socket de reserva e a verificação. As
execuções de aceite passaram com sobreposição das suítes.

### Decisão sobre a topologia da CI

A Architecture Review complementar aprovou o job único. Ele compila uma vez e
mantém no mesmo runner os bootJARs usados nos testes verticais e arquivados
pela CI de entrega. Jobs separados para build, testes por módulo, PromQL e
gate obrigatório facilitariam o diagnóstico e isolariam a disputa por portas
e memória **entre** módulos. Ainda haveria disputa dentro da própria suíte.
A divisão acrescentaria setup de runners, transferência e verificação de
artefatos e poderia elevar os minutos totais de runner ou duplicar compilação.

Reconsiderar a divisão se a CI hospedada mostrar pressão de recursos ou
instabilidade sob sobreposição, ou se houver evidência de redução adicional
do caminho crítico que justifique o custo. Antes da adoção, revisar o ADR 0011
para preservar o check obrigatório e vincular os binários testados e publicados
à mesma revisão e tentativa autorizadas.

### Comparação local em 16/12/2026

Foram feitos dois builds completos, primeiro sequencial e depois paralelo,
sobre cópias limpas do mesmo código (`259fb1e`). O ensaio usou Docker Desktop
Linux/amd64 com 6 CPUs lógicas e cerca de 3,7 GiB de RAM, Gradle 9.8.0 e a
mesma imagem Temurin 21.0.13+9 fixada por digest na CI de entrega. Cada execução
começou com uma cópia idêntica do cache de dependências e do Wrapper, e usou
`clean build prepararBootJarCi`, `--offline`, `--profile`, `--no-daemon` e
`--max-workers=2`. A variável da comparação foi `--no-parallel` ou `--parallel`.

| Medida | Sequencial | Paralelo |
| --- | ---: | ---: |
| Tempo decorrido do comando Gradle | 496,4s | 421,1s |
| Testes Java aprovados | 1.177 | 1.177 |
| Pico de memória anônima do contêiner do build | 1.977 MiB | 2.394 MiB |
| Mínimo de memória disponível na VM Linux | 1.103 MiB | 627 MiB |

A redução observada foi de **75,3s (15,2%) neste par local**. Os horários dos
JUnit confirmaram sobreposição das suítes. Os 73 XMLs por execução contêm
os mesmos casos, após normalizar parâmetros dinâmicos, com 538 do Banco DUP,
600 da API da Signatária e 39 do Worker, sem falhas, erros ou ignorados. Os
três `app.jar` coincidiram por SHA-256 com as respectivas saídas de `bootJar`
e entre os modos. A validação local também passou no PromQL, no actionlint
1.7.12 e nos 29 testes das guardas de publicação.

A memória foi amostrada a cada segundo. O pico do contêiner do build inclui
as JVMs filhas e exclui os contêineres irmãos do Testcontainers. Houve maior
consumo de memória em paralelo, sem falhas por falta de memória no ensaio.
O par local tem ordem fixa e cache de dependências aquecido. As medições do
runner hospedado e a conferência de proveniência estão registradas abaixo.

### Aceite operacional e encerramento

O mantenedor aprovou o aceite operacional e encerrou a otimização da CI com
o [PR #39](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/39),
integrado pelo [Merge Commit `360cddd`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/360cddd4182f675c87a21cd55b99730c5a7db427).
O check **Build e testes** superou a meta de 30s e 10% nas comparações de PR e
de push na `main`. Cada comparação usa a mesma chave de cache restaurada,
imagem Ubuntu e JDK entre controle e candidato.

| Execução | PR #38 | PR #39 | Redução do check | Etapa Gradle, #38 → #39 |
| --- | ---: | ---: | ---: | ---: |
| PR | [4m30s](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49827618061/job/153526746150) | [3m20s](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49850754371/job/153609036811) | 70s (25,9%) | 4m00s → 3m00s |
| Push na `main` | [4m49s](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49829771994/job/153534307968) | [3m31s](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49853410560/job/153618624052) | 78s (27,0%) | 4m01s → 2m57s |

As duas execuções do #39 passaram na primeira tentativa com os mesmos
1.177 casos Java dos respectivos baselines e com PromQL aprovado. O tempo
total da CI pós-merge caiu de 4m53s para 3m34s. Cada comparação cobre um par
de execuções hospedadas, sujeito à variação natural do runner. Os logs
mostraram sobreposição sem falhas observadas de contenção. A CI carece de
amostras de pico de CPU e memória para quantificar a margem de recursos.
[JUnit do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49850754371/artifacts/17024279568) ·
[JUnit pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49853410560/artifacts/17024788050)

A [publicação no GHCR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49854220893)
concluiu em 1m37s, ante [1m35s no #38](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49830879545).
Foram conferidos os SHA-256 dos ZIPs e JARs, os manifestos de origem e o digest
do JDK. Os três registros confirmam a tentativa 1 da CI `49853410560` de
push na `main` para o SHA `360cddd4182f675c87a21cd55b99730c5a7db427`.
O publicador verificou o JAR empacotado, e os digests conferidos no GHCR
coincidiram com os registros e as configurações das imagens analisadas pelo
Trivy, com zero achados `CRITICAL`. API e Worker formam o par da mesma
revisão e tentativa, conforme os ADRs 0007 e 0011.

| Imagem em `ghcr.io/lildtz` | Digest OCI confirmado | BootJAR da CI | Registro de publicação |
| --- | --- | --- | --- |
| `duplicata-escritural-financiamento-api` | `sha256:5d4b3166e45e678bd447680d3716eb5e71c982a16377a80fa3e50329c6979e88` | [17024808196](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49853410560/artifacts/17024808196) | [17025538246](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49854220893/artifacts/17025538246) |
| `duplicata-escritural-signataria-api` | `sha256:06706d25574a6b7345286d2e2874594759b3e624824878d9f7977d38e649b08f` | [17026146862](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49853410560/artifacts/17026146862) | [17025068022](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49854220893/artifacts/17025068022) |
| `duplicata-escritural-signataria-worker` | `sha256:109ed5a15d32980a4dc8ea28d23c26890e7053d8292243cc9096069982cadf29` | [17025457289](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49853410560/artifacts/17025457289) | [17024433836](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49854220893/artifacts/17024433836) |

### Alternativas avaliadas

- **Subida simultânea da API e do Worker na fixture vertical.** A candidata
  experimental reduziu a soma de três bootstraps locais de 62,6s para 52,5s
  (16,1%). A CPU acumulada aproximada nas janelas subiu de 163 para 260
  CPU-s. Os quatro novos testes somaram 24,9s em Linux e 29,1s em Windows
  quando executados isoladamente. O Code Review encerrou a candidata sem
  integração devido ao custo de CPU, à complexidade e à falta de ganho
  comprovado no caminho crítico. O ensaio usou ordem fixa e reutilizou o
  build entre braços, o que limita a comparação de memória. Patch e
  evidências experimentais foram preservados localmente.
- **Espera de expiração.** No pós-merge do #39, o teste de expiração real
  durou 30,1s. A suíte da Signatária API liberou o slot para o Worker cerca
  de 19s antes do fim da suíte do Banco DUP, e o Worker terminou por último.
  Nesse agendamento, ganhar até 19s no Banco DUP não antecipa o Worker.
  Preservou-se a prova de expiração real.
- **Outros ajustes.** O cache básico já teve hit nas comparações. A retirada
  de `clean` e o cache de saídas Gradle ficaram sem economia medida.
  PromQL levou cerca de 2s no pós-merge do #39. A divisão em jobs e forks
  adicionais ficaram sem evidência de ganho que compense o custo de recursos
  e operações adicionais.

## Atualização do Spring Boot para 4.1.4

A resolução Gradle do baseline confirmou o Spring Boot 4.1.2 nos três
executáveis e na biblioteca de processamento. O patch estável 4.1.4 está
disponível no Maven Central e no Gradle Plugin Portal. O incremento atualiza
a declaração central do plugin e o BOM consumido pelos quatro módulos.
[Release 4.1.4](https://github.com/spring-projects/spring-boot/releases/tag/v4.1.4) ·
[BOM 4.1.4](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.4/spring-boot-dependencies-4.1.4.pom)

A CVE-2026-59414 inclui a versão 4.1.2 e foi corrigida na linha OSS a partir
da 4.1.3. A condição descrita no advisory envolve matchers criados por
`EndpointRequest` e `PathRequest`. As cadeias de segurança do projeto usam
padrões de caminho explícitos e guardas de configuração do monitoramento.
A inspeção do código de produção não identificou uso desses matchers.
A atualização remove a versão afetada da plataforma como manutenção preventiva.
[Advisory da CVE-2026-59414](https://spring.io/security/cve-2026-59414/) ·
[Segurança do monitoramento](observabilidade.md)

O BOM 4.1.4 gerencia Spring Kafka 4.1.4 e mantém `kafka-clients:4.2.2`.
O POM do cliente ainda solicita LZ4 1.11.2 e Snappy 1.1.10.7. O Worker
mantém as constraints locais para LZ4 1.11.4 e Snappy 1.1.10.9 pelos
[critérios de remoção](#correção-temporária-dos-codecs-kafka-do-worker).
[POM Kafka 4.2.2](https://repo.maven.apache.org/maven2/org/apache/kafka/kafka-clients/4.2.2/kafka-clients-4.2.2.pom)

| Dependência | Runtime anterior | BootJARs da candidata |
| --- | --- | --- |
| Spring Framework | 7.0.10 | 7.0.12 |
| Spring Security | 7.1.2 | 7.1.4 |
| Tomcat | 11.0.27 | 11.0.30 |
| Jackson 3 | 3.1.7 | 3.1.9 |
| Jackson 2, somente na API da Signatária | 2.21.7 | 2.21.9 |
| LZ4 e Snappy, somente no Worker | 1.11.4 e 1.1.10.9 | 1.11.4 e 1.1.10.9 |

Com Java 21 no Windows, o Gradle Wrapper concluiu o `assemble` dos quatro
módulos e aprovou 98 testes focados, sem falhas ou casos ignorados nos XMLs
JUnit. Foram 15 casos no Banco DUP, 69 na API da Signatária e 14 no Worker.
A seleção cobriu a segurança HTTP e o monitoramento, a jornada de simulação
com Opt-out durante o lote e o consumo de LZ4 e Snappy no piloto com PostgreSQL
e Kafka em Testcontainers. A inspeção dos três bootJARs confirmou as versões
da tabela e a presença dos codecs somente no Worker. O relatório
`testRuntimeClasspath` do Worker confirmou a mesma seleção de codecs.

A origem e o empacotamento dos bootJARs seguem o
[ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md).

### Integração e publicação

O [PR #50](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/50)
integrou a atualização à `main` por Merge Commit
[`1e7d923`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/1e7d923c6b9595bc73931c165c7488a6a4053105).
O check **Build e testes** passou na revisão do PR e na tentativa 1 da CI
pós-merge. A publicação concluiu na tentativa 1 e as três imagens
`linux/amd64` foram conferidas no GHCR com a tag
`sha-1e7d923c6b9595bc73931c165c7488a6a4053105`.
[CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50144337769) ·
[CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50146031839/job/154630782666) ·
[Publicação no GHCR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50147039347)

Os digests das tags coincidiram com os registros de publicação. Os digests
de configuração dos manifestos coincidiram com os identificadores de imagem
dos relatórios Trivy. API e Worker da Signatária usam bootJARs da mesma
revisão e da mesma tentativa da CI pós-merge, conforme os ADRs 0007 e 0011.

| Imagem em `ghcr.io/lildtz` | Digest OCI confirmado | BootJAR da CI | Registro e Trivy |
| --- | --- | --- | --- |
| `duplicata-escritural-financiamento-api` | `sha256:c8c0e79e2a934f622fadf17c62629a3ebf1232d1bd9d89e9d4e5b91c755f7546` | [17156804434](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50146031839/artifacts/17156804434) | [17158388584](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50147039347/artifacts/17158388584) |
| `duplicata-escritural-signataria-api` | `sha256:e76122bf70a667adf80fa50ac93fbfe337ad9d39e53516825a452d4d9242aa07` | [17159635109](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50146031839/artifacts/17159635109) | [17159074607](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50147039347/artifacts/17159074607) |
| `duplicata-escritural-signataria-worker` | `sha256:230c63a136573520532e2ab0869de330c265f708a00b3cdd524d11caf4fa606d` | [17158837985](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50146031839/artifacts/17158837985) | [17160430203](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50147039347/artifacts/17160430203) |

### Comparação dos relatórios Trivy publicados

Na comparação por imagem com a publicação imediatamente anterior, do merge
`e442d7738a2131af80c8d3727df7da2cf3973936`, os relatórios Trivy 0.76.2
mantiveram os mesmos achados por classe, tipo, pacote e identificador, sem
mudança de severidade. Cada imagem registrou zero `CRITICAL`, dois `HIGH`,
54 `MEDIUM` e 17 `LOW`. Os dois `HIGH` continuam associados à
`CVE-2026-150246` nos pacotes `login` e `passwd`. A triagem permanece
pendente para os novos digests, conforme os
[critérios de aceite temporário](#aceite-temporário-proposto-da-cve-2026-150246).
[Relatórios da publicação anterior](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50135859082#artifacts)

A `CVE-2026-59414` não consta dos seis relatórios comparados. O inventário
anterior listava o Spring Boot 4.1.2, mas os três relatórios atualizados
omitem o Spring Boot. O número de pacotes Java inventariados caiu de 89
para 49 no Banco DUP, de 135 para 84 na API da Signatária e de 124 para 73
no Worker. A comparação de achados se limita aos componentes observados
pelo scanner.

A versão corrigida foi confirmada diretamente nos três bootJARs arquivados
pela CI. Os hashes SHA-256 dos ZIPs e dos JARs conferiram com os registros
de publicação. Os três JARs contêm `spring-boot` e
`spring-boot-actuator-autoconfigure` 4.1.4, com ausência de módulos Spring
Boot 4.1.2. O registro da publicação vincula esses JARs às imagens pelos
hashes verificados no empacotamento, conforme o ADR 0011.

### Correção da cobertura Java da guarda de publicação (F01)

A comparação entre os bootJARs e os relatórios arquivados mostrou que a
composição das bibliotecas foi preservada com atualizações de versão. O Trivy
0.76.2 omitiu 40 JARs no Banco DUP e 51 em cada executável da Signatária.
As novas omissões atingiram versões atualizadas. Os JARs Spring amostrados
dependem do índice Java para identificação, e a atualização diária do índice
antecedeu a publicação dessas versões. Os logs registravam o download do
índice pela tag, sem o digest necessário para identificar o snapshot histórico.
[Relatórios anteriores](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50135859082#artifacts) ·
[Relatórios do Boot 4.1.4](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50147039347#artifacts) ·
[Execução do índice Java](https://github.com/aquasecurity/trivy-java-db/actions/runs/49937497543)

**Implementação aprovada em Code Review.** O publicador inventaria os JARs em `BOOT-INF/lib`
do `/app/app.jar` da imagem efetiva e vincula o inventário ao ID da imagem
no relatório Trivy. Bloqueia quando faltar um JAR de terceiros ou quando
houver divergência de caminho, identidade ou versão. Usa o nome do JAR,
o caminho informado pelo Trivy, o PURL quando presente e as coordenadas
Maven embutidas quando identificáveis. A única exceção à reconciliação é
`duplicata-escritural-signataria-processamento.jar` nos executáveis API e
Worker da Signatária. O bloqueio de achados `CRITICAL` continua abrangendo
todo o relatório.

O workflow resolve e verifica o manifesto OCI do índice Java e entrega a
referência por digest ao Trivy, em cache novo. O registro de análise contém
o digest e o `UpdatedAt` lido do índice usado. A publicação inclui esse
registro com a proveniência existente. Para uma tag já publicada, o fluxo
confere a imagem pelo digest, aplica a mesma guarda e preserva a atribuição
de origem comprovável. Para uma tag nova, mantém a verificação do SHA-256
do JAR da tentativa autorizada da CI antes do push. A correção reforça a
guarda prevista no [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md).

**Validação local.** A reaplicação da guarda aos seis pares publicados de
bootJAR e relatório aceitou os três da revisão `e442d77` e rejeitou os três
de `1e7d923`, com 40, 51 e 51 JARs de terceiros omitidos, respectivamente.
A primeira execução diagnóstica usou a imagem do Banco DUP pelo digest
`sha256:c8c0e79e2a934f622fadf17c62629a3ebf1232d1bd9d89e9d4e5b91c755f7546`
e o Trivy 0.76.2 do publicador. O Trivy interrompeu a leitura antes da análise
Java porque o TAR exportado pelo Docker local não continha o blob de
configuração referenciado no manifesto.

**Diagnóstico complementar.** Os blobs da mesma imagem foram conferidos
contra o manifesto publicado e carregados em uma tag local temporária. A
exportação por `docker image save` continha os nove blobs esperados, com
tamanhos e SHA-256 conferidos. O `/app/app.jar` do TAR correspondia ao hash
registrado pelo publicador. O Trivy 0.76.2 analisou o TAR uma vez com o
índice Java `sha256:ccaaf6ebec507c32bea89ea4c66d99c37b977ac2d30c1a861bbfbee2d455304b`,
cujo `UpdatedAt` é `2026-12-17T00:59:36.466956448Z`.

O diagnóstico reproduziu o inventário Java e os achados do relatório
publicado do Banco DUP. O Trivy identificou 49 dos 89 JARs, com 40 omissões,
incluindo o Spring Boot 4.1.4. A guarda bloqueou a reconciliação com o ID
de configuração verificado no TAR. O relatório complementar tem SHA-256
`e0dbbb8fc6644cdaab08b7e331643a692881862fb10e6bbceb01e823e1a5f1b4`.

Houve um segundo bloqueio ao usar a saída de `docker image inspect` no
Docker Desktop local. Seu campo `.Id` retornou o digest do manifesto
`sha256:c8c0e79e2a934f622fadf17c62629a3ebf1232d1bd9d89e9d4e5b91c755f7546`,
enquanto o Trivy registrou o digest de configuração
`sha256:c32c5baa3d2846bb7302594be1a500799c76a503348fc3a6e2ef4ebaa96be2b3`.
Na implementação anterior ao F02, a comparação de identificadores rejeitou
esse resultado antes da reconciliação. A incompatibilidade foi observada no
ambiente local.

**Biblioteca interna da Signatária.** Os bootJARs publicados da API e do
Worker contêm o mesmo `duplicata-escritural-signataria-processamento.jar`,
com SHA-256 `d368e35da6e9513882f986a6ec526713f19b49149056e78d7cd862552177945c`.
A inspeção encontrou 165 classes rastreadas às fontes do módulo, 11 recursos
próprios e zero JARs embutidos. Spring Data JPA, Spring JDBC, Hibernate,
Jackson, Micrometer e SLF4J estão em JARs separados de `BOOT-INF/lib` e
continuam sujeitos à guarda.
[BootJAR da API](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50146031839/artifacts/17159635109) ·
[BootJAR do Worker](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50146031839/artifacts/17158837985)

### Identidade da imagem analisada (F02)

**Implementação aprovada em Code Review.** O publicador usa o identificador local do
Docker como referência imutável tanto para ler o JAR da imagem quanto para
exportar o TAR consumido pelo Trivy. A guarda vincula o inventário e o
relatório pelo SHA-256 do blob de configuração referenciado em
`manifest.json`. O publicador rejeita manifesto ou configuração ausente,
duplicado ou não regular e confere o nome do blob quando contém um digest
OCI. O mesmo cálculo é usado na conferência pós-push do ADR 0011.

Os quatro testes Python afetados passaram. Na amostra arquivada do Banco DUP,
o digest de configuração do TAR coincidiu com o `Metadata.ImageID` do Trivy.
A guarda avançou para a reconciliação e continuou bloqueando as 40 omissões
do F01. A validação reutilizou o TAR e o relatório do diagnóstico anterior.

Em 18/12/2026 às 11:18 UTC, a consulta ao manifesto do mirror do publicador
confirmou a troca do índice Java para
`sha256:c4d725882a5baa6f1792587ef2af7d9a55de92e8f75c671865ce0ef63a05335e`.
[Manifesto do índice Java no mirror](https://mirror.gcr.io/v2/aquasec/trivy-java-db/manifests/1)

**Diagnóstico de 18/12/2026.** O fluxo corrigido exportou a imagem publicada
do Banco DUP, com digest de manifesto
`sha256:c8c0e79e2a934f622fadf17c62629a3ebf1232d1bd9d89e9d4e5b91c755f7546`,
e conferiu a integridade dos nove blobs do TAR. O Trivy 0.76.2 analisou
essa imagem uma vez com o novo índice Java fixado por digest, com
`UpdatedAt` igual a `2026-12-18T01:05:16.35370485Z`. O `Metadata.ImageID`
coincidiu com o digest da configuração no TAR
`sha256:c32c5baa3d2846bb7302594be1a500799c76a503348fc3a6e2ef4ebaa96be2b3`.

O Trivy identificou 49 dos 89 JARs empacotados. Persistiram 40 omissões,
incluindo o Spring Boot 4.1.4. A guarda F01 rejeitou o inventário incompleto
com código de saída 1. O relatório tem SHA-256
`c92587e7f11735a9d24d018070834e5ebb5c55256acd3c8a2b7b6cbd3979284a`.

### Encerramento da revisão técnica de F01 e F02

As implementações de F01 e F02 foram aprovadas em Code Review. O diagnóstico
local do Banco DUP confirmou a identidade da
imagem com F02 e o bloqueio de cobertura incompleta com F01. O novo
snapshot do índice Java identificou 49 dos 89 JARs e deixou a recuperação
da cobertura pendente para operação.

A investigação dessa cobertura foi postergada. A guarda bloqueia a
publicação ou a confirmação de reutilização de qualquer imagem com omissões
ou divergências no inventário de JARs de terceiros. O diagnóstico com o
novo snapshot se restringiu ao Banco DUP.

### Encerramento de Security e publicação do MCP Server

| Entrega | Merge na `main` | CI pós-merge | Publicação no GHCR |
| --- | --- | --- | --- |
| Security ([PR #51](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/51)) | `6b0f2ef5c825d50e9a3a78162b1c5381d590ce6b` | [Aprovada](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50362369523) | [Bloqueada](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50363079145) por inventário Java incompleto nas três imagens |
| MCP Server ([PR #52](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/52)) | `e54f570a92addd0fbe09db40814c441f5484e879` | [Aprovada](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50366558781) | [Bloqueada](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50367471455) pela guarda de inventário Java nas três imagens |

O PR #51 integrou F01, que reconcilia o inventário de JARs empacotados com
o relatório Trivy, e F02, que vincula o relatório à configuração da imagem
inspecionada. As duas publicações foram interrompidas antes do push.

Na execução do PR #52, o job do Banco DUP registrou divergência de identidade
ou versão para `nimbus-jose-jwt-10.9.1.jar`. Os jobs da API e do Worker da
Signatária registraram inventário Java incompleto. A causa da divergência
ficou pendente naquele encerramento. [Log do Banco DUP](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50367471455/job/155385394207)

### Recuperação parcial da publicação no GHCR

As publicações dos PRs #54, #55 e #56 bloquearam cada executável da Signatária
por 51 omissões e o Banco DUP por divergência no caminho de
`nimbus-jose-jwt-10.9.1.jar`. No PR #57, os relatórios recuperaram os 51
caminhos ausentes de cada executável da Signatária em relação ao PR #56.
Os 103 caminhos de JAR no bootJAR do Banco DUP constam no relatório do PR #57.
A recuperação coincidiu com o snapshot do índice Java de 21/12/2026
(`UpdatedAt` `2026-12-21T01:02:40.439660035Z`, digest OCI
`sha256:5db1342f07d9a1bc3bb3b0904f9a33a5cde3c88200a2df9891a95b498fd094e1`).
A causa das omissões anteriores no catálogo do Trivy permanece indeterminada.
[Publicação do PR #54](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50419290486) ·
[Publicação do PR #55](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50506667447) ·
[Relatórios do PR #56](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50532058158#artifacts) ·
[Relatórios do PR #57](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50806734982#artifacts)

O Trivy reportou `com.nimbusds:nimbus-jose-jwt:10.9.1`,
`com.github.stephenc.jcip:jcip-annotations:1.0-1` e `com.google.code.gson:gson:2.13.1`
no mesmo caminho. As três coordenadas constam nos metadados Maven do JAR.
A F01 rejeitou o primeiro componente embutido ao compará-lo com o nome do
arquivo físico. Os relatórios do PR #57 registraram zero `CRITICAL` e dois
achados `HIGH` por imagem para a mesma vulnerabilidade de SO em `login` e
`passwd`. [BootJAR do Banco DUP](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50805931910/artifacts/17440405919) ·
[Relatório do Banco DUP](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50806734982/artifacts/17440106757) ·
[CVE-2026-150246](https://ubuntu.com/security/CVE-2026-150246)

**Correção integrada pelo PR #58.** A F01 exige um pacote principal por JAR de terceiros.
Entradas adicionais no mesmo caminho exigem coordenadas Maven comprovadas
pelos metadados embutidos e PURL coerente quando presente. Uma repetição da
mesma coordenada no mesmo caminho continua bloqueada. A guarda F02, a exceção
exata da biblioteca interna da Signatária e o bloqueio `CRITICAL` sobre todo
o relatório seguem aplicáveis. O fluxo de origem, empacotamento e publicação
segue o [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md).
A reaplicação local da F01 aos três pares de bootJAR e relatório do PR #57
reproduziu o bloqueio do Nimbus na versão anterior e aceitou os três pares
com a correção, a partir dos relatórios arquivados. Os 37 testes Python das
guardas de publicação passaram, incluindo os casos de pacote principal
ausente, componente divergente, duplicata e bloqueio `CRITICAL`.

**Publicação e aceite.** Para a revisão `e4b34d42267ee5b691841ec0496fede909ed588d`,
a tentativa 1 da publicação `50806734982` publicou o par da Signatária a partir
da tentativa 1 da CI `50805931910`. Os manifestos e os digests de configuração
conferiram com os registros de publicação e análise. O GHCR retornou
`404 MANIFEST_UNKNOWN` para a tag do Banco DUP. O aceite operacional dessa
recuperação foi obtido na revisão posterior do PR #58.
[CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50805931910) ·
[Registros de publicação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50806734982#artifacts)

| Imagem da Signatária | Digest OCI confirmado no GHCR |
| --- | --- |
| API | `sha256:7ff6019075d1b98856d32f1253870a54d259015a2ecc0ae15429211ed2971f9f` |
| Worker | `sha256:36f5efc0d31f7fc7c425583949bd3279fef7781d46c2d1b99640a43f9cc48959` |

### Aceite operacional da recuperação do GHCR

O [PR #58](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/58)
integrou a correção da F01 no merge `fdf544f467f16983cbcd23da2bd2eaf4f23442d0`.
A tentativa 1 da [CI de push na main](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50824243602)
aprovou **Build e testes**. A tentativa 1 da [publicação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50825328366)
autorizou essa mesma revisão e tentativa e publicou os três executáveis.

| Imagem | Digest OCI confirmado no GHCR | BootJAR da CI | Registro e relatório |
| --- | --- | --- | --- |
| Banco DUP API | `sha256:8c79dbb5e937073f66586adf4fa9f753b8afc93314492d363d6eb521ee34456e` | [17448571908](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50824243602/artifacts/17448571908) | [17447699969](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50825328366/artifacts/17447699969) |
| Signatária API | `sha256:adf7e5f609b24d42e3ccf9f6e240a68b53c1694f40ba4f11e7a7d07025089c73` | [17447869068](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50824243602/artifacts/17447869068) | [17447967415](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50825328366/artifacts/17447967415) |
| Signatária Worker | `sha256:3c5e8e815625fe00c82e8ae2c211df7f19216b0937a8ca93af0825b1d48e9a7a` | [17448357537](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50824243602/artifacts/17448357537) | [17448512272](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50825328366/artifacts/17448512272) |

Os bytes dos manifestos e das configurações no GHCR conferiram com os digests
registrados. Os rótulos OCI identificam o mesmo SHA Git nas três imagens
`linux/amd64`. Os digests de configuração conferiram com `Metadata.ImageID`
dos relatórios Trivy (F02). Os SHA-256 dos ZIPs de evidência e dos bootJARs
foram conferidos. O manifesto de origem de cada bootJAR e o registro do
publicador vincularam o hash do JAR empacotado à mesma CI autorizada, incluindo
o par API/Worker da Signatária. [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

A reaplicação da F01 aos relatórios arquivados aceitou os três inventários.
O Banco DUP reconciliou o Nimbus e seus componentes embutidos. A API e o Worker
da Signatária mantiveram a exceção específica da biblioteca interna. Cada
relatório registrou zero `CRITICAL`, com dois `HIGH`, 90 `MEDIUM` e 17 `LOW`.
O índice Java por digest foi o snapshot de 21/12/2026 já identificado na
publicação parcial. A verificação reutilizou os artefatos arquivados.

### Entrega da consulta regulatória

Na revisão `16df3a5cd4e8ec4475b1f8f9182334f0ccd6668e` do [PR #60](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/60), a CI pós-merge aprovou **Build e testes** e a publicação no GHCR foi concluída para Banco DUP API, Signatária API e Signatária Worker. O agente e o servidor regulatório são executáveis distribuídos para uso local. A avaliação de recuperação e síntese com modelos reais permanece pendente. [Encerramento do ADR 0016](adr/0016-consulta-regulatoria-local.md#encerramento-da-entrega)

Fonte da evidência de CI e publicação para essa revisão: confirmação do mantenedor.

### Entrega da memória conversacional

O [PR #62](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/62)
integrou o ADR 0017 à `main` no merge `9d718361a2c1a889f3a8297dc290529746d2d7c4`.
O check **Build e testes** da CI pós-merge foi aprovado. A publicação no GHCR
foi concluída para Banco DUP API, Signatária API e Signatária Worker. A CLI
financeira é executada localmente pelo bootJAR. O deployment remoto segue
postergado. [Aceite operacional do ADR 0017](adr/0017-memoria-conversacional-do-agente-financiamento.md#integração-e-aceite-operacional)

Fonte da evidência de CI e publicação no GHCR para essa revisão: confirmação do mantenedor.

### Publicação parcial após o merge do ADR 0018

Em 22/12/2026, o PR #64 integrou a entrega técnica aprovada do ADR 0018 na
`main`, no SHA `ed7b0545ba5918f598ce74d18f20226ca7879408`. O check **Build e testes**
passou na CI de push `51148577197`. A publicação `51150005321` ficou parcial:
a API da Signatária concluiu a publicação e os jobs abaixo falharam na
tentativa 3. [CI de push](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51148577197) ·
[Publicação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51150005321/attempts/3)

| Imagem em `ghcr.io/lildtz` | Job | Artefato da tentativa 3 | Entradas Java no relatório |
| --- | --- | --- | ---: |
| `duplicata-escritural-financiamento-api` | [157972958627](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51150005321/job/157972958627) | [17587626089](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51150005321/artifacts/17587626089) | 105 |
| `duplicata-escritural-signataria-worker` | [157972959461](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51150005321/job/157972959461) | [17586733472](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51150005321/artifacts/17586733472) | 124 |

Os dois jobs validaram os bootJARs da CI autorizada, passaram pela reconciliação
do inventário Java (F01) e pelo vínculo entre a imagem e o relatório (F02).
Os SHA-256 dos ZIPs conferem com os metadados do GitHub. Os relatórios identificam
o SHA do merge e os IDs das imagens empacotadas, com zero achados críticos.

Na etapa **Publicar somente tag ainda ausente**, o `docker push` terminou com
`unknown blob` e código 1, antes da confirmação do digest remoto. No Worker,
as oito camadas apareciam como enviadas ou existentes, sequência compatível
com uma rejeição na gravação do manifesto. Os logs disponíveis omitem a
operação HTTP e o digest do blob. Os ZIPs contêm os relatórios Trivy e os
metadados do índice Java. O registro `*-publicacao.json` ficou ausente.

A causa no registro segue pendente de diagnóstico pelo suporte do GitHub.
A evidência disponível é insuficiente para classificar a falha como transitória
ou justificar alteração no workflow. A recuperação deve preservar F01, F02,
os bootJARs da tentativa de CI autorizada, a proteção contra sobrescrita e a
confirmação do digest remoto. A promoção do par API/Worker da Signatária depende
da confirmação dos dois digests para a mesma revisão e tentativa de CI autorizada.
[ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

### Recuperação da publicação no merge do ADR 0019

O [PR #66](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/66) foi integrado à `main` em `fb6d5667f927814267df19685fd3a57ef4a1169d`. A confirmação do mantenedor para esse SHA é a fonte do registro da CI pós-merge aprovada e da publicação concluída no GHCR para os três executáveis da plataforma.

| Imagem em `ghcr.io/lildtz` | Publicação nesta revisão |
| --- | --- |
| `duplicata-escritural-financiamento-api` | Concluída |
| `duplicata-escritural-signataria-api` | Concluída |
| `duplicata-escritural-signataria-worker` | Concluída |

A API do Banco DUP e o Worker da Signatária voltaram a ser publicados nesta revisão. O erro `unknown blob` da revisão anterior permanece com causa indeterminada. A identificação por digest e a conferência da revisão e da tentativa autorizada do par API/Worker continuam exigidas para promoção. [ADR 0007](adr/0007-topologia-operacional-api-worker.md) · [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

### Publicação no merge do ADR 0020

O [PR #68](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/68) integrou o ADR 0020 à `main` no merge `47e377eae05c033fc787466fd160416b45c8d87b`. O mantenedor confirmou a aprovação do check **Build e testes** na CI pós-merge e a publicação bem-sucedida das três imagens dessa revisão no GHCR.

| Executável | Imagem no GHCR |
| --- | --- |
| API do Banco DUP | `ghcr.io/lildtz/duplicata-escritural-financiamento-api` |
| API da Signatária | `ghcr.io/lildtz/duplicata-escritural-signataria-api` |
| Worker da Signatária | `ghcr.io/lildtz/duplicata-escritural-signataria-worker` |

O deployment remoto permanece postergado. [Registro de integração](adr/0020-seguranca-e-guardrails-de-ia.md#integração-e-publicação) · [Evidências dos guardrails](evidencias/guardrails/consolidacao.md)

### Publicação no merge do ADR 0021

O [PR #70](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/70) integrou o ADR 0021 à `main` no merge `f32fa71c0ea2df4b6cbb7fc61e1548ee6a47a0d1`. O mantenedor confirmou a aprovação do check **Build e testes** na CI pós-merge e a publicação das três imagens dessa revisão no GHCR, incluindo a API do Banco DUP e o par API/Worker da Signatária. O deployment remoto permanece postergado. [Registro de integração](adr/0021-planejamento-inteligente-de-financiamento.md#integração-e-publicação)

### Publicação no merge do ADR 0022

O [PR #72](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/72) integrou o ADR 0022 à `main` no merge `2d3d329a000137050a52a5a25ddce405935bc002`. O check **Build e testes** da CI pós-merge foi aprovado. A publicação no GHCR foi concluída para Banco DUP API, Signatária API e Signatária Worker. A confirmação do mantenedor para esse SHA é a fonte das evidências de CI e publicação. O deployment remoto permanece postergado. [Registro de integração](adr/0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md#integração-e-publicação)

### Publicação no merge do ADR 0023

O [PR #74](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/74) integrou o incremento 1 à `main` no merge `20e09bd015222f0cfda0642761266bd2834012ab`. O check **Build e testes** da CI pós-merge foi aprovado. As três imagens dessa revisão foram publicadas no GHCR: Banco DUP API e o par Signatária API e Worker. A confirmação do mantenedor para esse SHA é a fonte das evidências de CI pós-merge e publicação. [Integração e publicação](adr/0023-explicabilidade-dos-resultados-financeiros.md#integração-e-publicação)

### Publicação no merge do ADR 0024

O [PR #76](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/76) integrou os incrementos 1 e 2 à `main` no merge `7907d58ad66ca243b77c9924a60e5af16df80abe`. A CI pós-merge aprovou **Build e testes**. A publicação no GHCR da mesma revisão concluiu os jobs para `ghcr.io/lildtz/duplicata-escritural-financiamento-api`, `ghcr.io/lildtz/duplicata-escritural-signataria-api` e `ghcr.io/lildtz/duplicata-escritural-signataria-worker`. A publicação do par da Signatária preserva a revisão comum. A confirmação do mantenedor para esse SHA é a fonte do aceite da CI pós-merge e da publicação no GHCR. [CI #157](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/52824574107) · [Publicar imagens #81](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/52825654965) · [ADR 0024](adr/0024-registro-de-intencao-de-financiamento.md#integração-e-publicação)

### Publicação no merge do ADR 0025

O [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78) integrou os três incrementos à `main` no merge `313c4e504ff602e4a6e34ef6e909524a0ed2987d`. O check **Build e testes** da CI pós-merge foi aprovado e a publicação no GHCR da revisão foi concluída para Banco DUP API e o par Signatária API e Worker. O modo web é distribuído no bootJAR local do Agente. [Integração e publicação](adr/0025-interface-conversacional-do-agente-financiamento.md#integração-e-publicação)

## 4.5.3 — Deployment remoto postergado

Antes de escolher provedor, definir orçamento mensal (compute, PostgreSQL,
storage, registry/egress, logs e backups), ambiente, TLS, acesso e responsável
operacional. O deployment remoto foi postergado para o final do projeto, sem
contratação de infraestrutura. A autenticação atual é exclusivamente
local/simulada e não constitui solução pronta de produção.

Implantar as imagens **publicadas por digest**, sem recompilar no destino.
Configuração e secrets variam por ambiente e ficam fora da imagem. Antes de
promover, validar conectividade PostgreSQL, migration pontual da Signatária, identidade da integração,
readiness dos executáveis e smoke test autenticado do fluxo aprovado. Health isolado não
atesta autorização/consulta de recebíveis. Definir timeout de startup e critérios
de sucesso/falha de modo explícito no mecanismo de deploy escolhido.

Registrar os digests anteriores e os novos junto com a configuração da versão.
Rollback deve reaplicar os digests anteriores, esperar readiness e repetir o smoke test,
com logs/evidência do resultado. Flyway pode ter alterado o banco: rollback de
imagem não reverte migrations. Antes de deploy, verificar compatibilidade das
migrations com a versão anterior e planejar backup/restauração quando necessário.
Ensaiar o procedimento em ambiente de teste antes de qualquer promoção.
O primeiro corte da Signatária e o retorno ao artefato combinado compatível
seguem a etapa 3 do [ADR 0007](adr/0007-topologia-operacional-api-worker.md#7-decisão-complementar--dois-executáveis-da-signatária).

Trade-off: adiar o destino evita custo e operação prematuros; publicação por
digest já define a fronteira necessária entre build e deploy.
