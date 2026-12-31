# Execução local da Signatária

Execute os comandos a partir da raiz do repositório `duplicata-escritural-financiamento`.
O nome lógico do projeto Gradle continua `duplicata-escritural-plataforma`.

Para executar as aplicações em containers, consulte o [empacotamento Docker da
4.5.1](../../docs/continuous-delivery.md#build-e-execução-local). O guia usa
configuração externa e portas de aplicação publicadas somente em loopback;
o PostgreSQL existente e seus volumes são preservados. O Compose de monitoramento
da 4.4 permanece independente e inalterado.

A **4.5.1 está aprovada tecnicamente em Code Review, sem achados bloqueantes**,
com commit local autorizado. As duas imagens foram construídas e validadas
localmente: 324 testes Gradle e seis PromQL aprovados, health, segurança básica,
graceful shutdown e SHA-256 idêntico dos JARs recompilados verificados. As imagens
continuam exclusivamente locais; 4.5.2 e 4.5.3 estão planejadas. A 4.5 não está
concluída nem integrada à `main`. As limitações de CVEs, ARM64, autenticação local
e fluxo financeiro completo pelos containers permanecem no guia de CD.

`duplicata-escritural-signataria-api` é a aplicação existente, anteriormente chamada
`duplicata-escritural-escrituradora-api`. A renomeação prevista no ADR 0003 preserva
o comportamento de bootstrap, Actuator e persistência. Escrituração implementa
recebimento, consulta e processamento assíncrono com criação local de Duplicata.
O agendador está desabilitado por padrão; sua configuração está no guia abaixo.
O [guia de Escrituração Manual](../../docs/escrituracao-manual.md) descreve o contrato,
o cadastro local do Sacador e o provisionamento de tokens sem segredos versionados.
Registro e IUD regulatório continuam planejados. CONCLUIDO representa somente a criação local.
`duplicata-escritural-interoperabilidade-api` é uma aplicação futura.

Inicie o PostgreSQL com Docker disponível:

```powershell
docker compose -f infra/local/docker-compose.yml up -d postgres-escrituradora
.\gradlew.bat :duplicata-escritural-signataria-api:bootRun '--args=migrar'
.\gradlew.bat :duplicata-escritural-signataria-api:bootRun
```

Sem perfil `local`, as rotas de Escrituração ficam bloqueadas. Execute `migrar`
antes dos dois processos, com as credenciais de DDL fornecidas para essa
invocação. A API e o Worker usam as credenciais de runtime e validam o
histórico Flyway e o schema Hibernate ao subir.

A aplicação continua na porta 8081, com health check em
`http://localhost:8081/actuator/health` e exposição de Actuator `health,info`.

Os identificadores de infraestrutura permanecem inalterados:

* banco, usuário padrão e schema: `escrituradora`;
* variáveis: `ESCRITURADORA_DB_HOST`, `ESCRITURADORA_DB_PORT`,
  `ESCRITURADORA_DB_NAME`, `ESCRITURADORA_DB_USERNAME` e `ESCRITURADORA_DB_PASSWORD`;
* serviço Compose: `postgres-escrituradora`;
* volume Compose: `postgres-escrituradora-data`;
* histórico Flyway: `escrituradora.flyway_schema_history`;
* Hibernate: `ddl-auto: validate`, com schema padrão `escrituradora`.

Valores de conexão e credenciais existentes foram preservados. A renomeação não
exige migração física do banco, recriação do serviço ou remoção de volumes.

Para validar o projeto:

```powershell
.\gradlew.bat projects
.\gradlew.bat clean build
```

O teste `SignatariaApplicationTests` utiliza Testcontainers com PostgreSQL
`postgres:18-alpine`, verifica a inicialização do contexto Spring, a conexão,
o histórico Flyway no schema `escrituradora` e executa `flyway.validate()`.
Os testes HTTP também usam PostgreSQL descartável e tokens aleatórios gerados
durante a execução. Eles requerem Docker e não utilizam o banco persistente do Compose.

Reimporte o projeto Gradle no IntelliJ após a renomeação e atualize eventuais
configurações locais de execução para `br.com.duplicataescritural.signataria.SignatariaApplication`.
Os metadados gerados em `.idea/` não devem ser editados ou versionados por esta refatoração.

## Piloto Kafka da Escrituração

O perfil Compose `kafka` acrescenta um broker KRaft local da Signatária,
com porta em loopback. Inicie a API e o Worker no host com Spring `local`
e habilite o piloto e o processamento nos dois. Configure broker, polling,
lote e retenção no Worker. A varredura PostgreSQL é exigida com Kafka ativo.

```powershell
docker compose -f infra/local/docker-compose.yml --profile kafka up -d
docker compose -f infra/local/docker-compose.yml exec kafka-escrituradora /opt/kafka/bin/kafka-topics.sh --bootstrap-server 127.0.0.1:9092 --create --if-not-exists --topic signataria.escrituracao.executar.v1 --partitions 1 --replication-factor 1
docker compose -f infra/local/docker-compose.yml exec kafka-escrituradora /opt/kafka/bin/kafka-topics.sh --bootstrap-server 127.0.0.1:9092 --create --if-not-exists --topic signataria.escrituracao.executar.v1.dlt --partitions 1 --replication-factor 1
```

```yaml
signataria:
  escrituracao:
    processamento:
      habilitado: true
    kafka:
      habilitado: true
      bootstrap-servers: localhost:9092
      polling: 1s
      lote: 16
      retencao: 7d
```

O piloto nasce desabilitado. Para desligá-lo, ajuste `kafka.habilitado`
para `false` na API e no Worker, e reinicie ambos com `processamento.habilitado` ativo no Worker.
A varredura assume a execução. As linhas já gravadas continuam na Outbox,
com publicação e expurgo suspensos. Ao reativar o piloto, o relay retoma
as pendências existentes. Comandos admitidos sem Kafka continuam na
varredura, inclusive quando o cliente repete uma requisição idempotente.
A ativação não cria registros retroativos na Outbox.

Use `docker compose ... stop kafka-escrituradora`
para simular indisponibilidade, mantendo o PostgreSQL e a Signatária
ativos. Pendências ficam na Outbox até o ACK e a marcação confirmada.
O expurgo remove apenas publicações já marcadas e fora da janela de
retenção. Para retomar a publicação, inicie o broker com o mesmo volume.
[Processamento e limites](../../docs/processamento-assincrono-escrituracao.md#piloto-com-kafka)

## Composição local da Signatária

Após `migrar`, execute os dois subprojetos em terminais separados, com a
mesma conexão ao primário e os perfis e flags de cada fluxo. Use as
identidades provisionadas apenas na API. Exemplo de inicialização do Worker:

```powershell
.\gradlew.bat :duplicata-escritural-signataria-worker:bootRun '--args=--spring.profiles.active=local'
```

A API usa 8081. O Worker usa `127.0.0.1:8082`. Ambos expõem
`/actuator/health/liveness` e `/actuator/health/readiness`. A readiness
verifica acesso ao primário gravável. Em `monitoramento`, Prometheus
usa autenticação Basic operacional nos dois processos.

Configure os tetos de conexões com `SIGNATARIA_API_DB_POOL` (10) e
`SIGNATARIA_WORKER_DB_POOL` (4), considerando o limite total do PostgreSQL.
O Worker inicia com uma thread de varredura, um relay separado e um
consumidor Kafka. Em desligamento gracioso, suspenda o ingresso da API e
envie `SIGTERM` aos processos. O Worker encerra novas reservas e o listener
para após o registro em curso. As fases do Spring têm limite de 25 s cada.
O [aceite integrado do ADR 0007](../../docs/adr/0007-topologia-operacional-api-worker.md#ensaio-integrado-da-etapa-3)
registra o ensaio local e as condições para promoção.
[ADR 0007](../../docs/adr/0007-topologia-operacional-api-worker.md#7-decisão-complementar--dois-executáveis-da-signatária)

### Privilégios do banco

Provisione identidades distintas para o migrador, a API e o Worker. Execute
`migrar` como o proprietário do schema e das tabelas. Conceda aos runtimes
`CONNECT` na base, `USAGE` no schema, leitura do histórico Flyway, acesso DML
às tabelas do fluxo e uso das sequências necessárias. Preserve o histórico Flyway
fora das concessões de escrita. Garanta que as identidades de runtime não sejam
donas dos objetos, nem herdem permissões de criação ou alteração via outros
papéis, `PUBLIC` ou permissão `TEMP` na base dedicada. Forneça senhas fora do
repositório e use as credenciais do migrador apenas durante a execução pontual.

## Corte e rollback da autoridade temporal

Planeje uma janela com a Signatária parada entre as revisões. Troque
Escrituração e Outbox juntas, incluindo admissão, varredura, consumidor
Kafka, relay, confirmação e retenção. Troque Opt-in, Opt-out e Agenda
juntos pela dependência da mesma concessão. A troca inclui também as APIs
de autorização legada na Signatária API.
[ADR 0010](../../docs/adr/0010-autoridade-temporal-distribuida-da-signataria.md)

1. Registre os artefatos atual e anterior, o schema Flyway, a configuração
   de habilitação dos processamentos, o grupo Kafka, os offsets e os
   totais de comandos pendentes, reservas e eventos da Outbox. Confirme
   que o artefato de retorno aceita o schema e os registros da candidata.
2. Suspenda novas requisições e consultas que dependem de vigência.
   Drene as requisições e transações em curso e encerre os agendadores,
   o relay e os consumidores. Confirme que não restam instâncias nem
   sessões da revisão anterior ou membros ativos do grupo dessa revisão.
   Registre fora do banco a última amostra confiável do relógio do
   primário após a drenagem.
3. Confira o primário no mesmo endereço de conexão que a Signatária
   usará e valide seu relógio conforme a seção abaixo. Ative apenas a
   revisão de destino, usando o mesmo PostgreSQL, o mesmo Kafka e o mesmo
   grupo de consumo. Mantenha o ingresso suspenso até verificar saúde,
   avanço das filas, diminuição das pendências e o comportamento das
   consultas com autorização vigente e revogada.
4. Deixe a recuperação normal retomar comandos pendentes, tentativas
   agendadas e reservas à medida que expiram. Preserve tokens, contadores
   de tentativa, prazos e offsets. Um evento com ACK sem confirmação no
   banco pode ser republicado com o mesmo identificador. Se a recuperação
   deixar de avançar, investigue a fonte temporal, a fila e os limites da
   política antes de reabrir o ingresso.

Para rollback, repita a drenagem antes de iniciar o artefato anterior.
Preserve o banco, o broker e os offsets que receberam operações na
candidata. Para retornar ao combinado de `2f2a467` com credencial sem DDL,
confirme previamente o histórico V11 e as somas de verificação, e inicie
esse artefato com `spring.flyway.enabled=false` e Hibernate em `validate`.
Confirme que os relógios de **todas** as JVMs de destino estão
sincronizados com a referência de tempo e que nenhum ficou atrás do
último marco confiável da autoridade que gravou os dados. Se o schema
ou os dados exigirem conversão, ou se houver dúvida sobre o relógio,
mantenha o ingresso suspenso e avalie a recuperação antes da retomada.

### Sincronização e regressão do relógio do primário

Antes do corte, após troca de primário e após alerta de desvio, confira
o serviço de sincronização dos hosts do primário e das réplicas com a
referência de tempo confiável do ambiente. Na conexão usada pela
Signatária, colete amostras sucessivas em UTC.

```sql
SELECT NOT pg_is_in_recovery() AS fora_de_recuperacao,
       clock_timestamp() AT TIME ZONE 'UTC' AS instante_utc;
```

Confirme também que o endereço aponta para o primário autorizado.
As amostras devem avançar, respeitar a tolerância de desvio do ambiente
e alcançar o último marco confiável. A comparação entre amostras
detecta regressão observada. A comparação com a referência externa
detecta desvio que uma sequência crescente pode ocultar.

Se o tempo recuar, avançar fora da tolerância ou perder a referência
confiável, suspenda as decisões afetadas, incluindo leitores de vigência
e retenção. Registre o intervalo de exposição e verifique reservas,
retentativas, publicações, expurgos e autorizações afetadas. O fencing
bloqueia tentativas substituídas. O relógio civil ainda pode antecipar ou
atrasar a expiração. Retome após estabilizar a sincronização, reconciliar
os efeitos observados e conferir o marco. Preserve os instantes
persistidos. [Funções temporais do PostgreSQL](https://www.postgresql.org/docs/18/functions-datetime.html#FUNCTIONS-DATETIME-CURRENT) ·
[Estado de recuperação do PostgreSQL](https://www.postgresql.org/docs/18/functions-admin.html#FUNCTIONS-RECOVERY-INFO)

## Validação vertical Banco DUP–Signatária (Entrega 3.4)

Com Java 21 e Docker disponíveis, execute na raiz:

```powershell
.\gradlew.bat :duplicata-escritural-financiamento-api:test --tests '*FluxoConsultaAutorizadaVerticalTests'
```

O teste executa `migrar` no PostgreSQL descartável e inicia os bootJARs da API e do
Worker da Signatária com perfil `local` e portas dinâmicas. O Worker executa a
varredura habilitada. O Banco DUP usa seu contexto
Spring e `RestClient`, sem servidor HTTP de entrada. A fixture provisiona apenas
Sacadores e credenciais efêmeras; duplicatas e autorizações são criadas pelos
contratos HTTP reais. Não requer `bootRun`, Compose ou tokens configurados manualmente.
Os dados persistentes locais não são utilizados. Contextos, processos e container
são encerrados ao final; logs temporários são preservados apenas em falha.

O fluxo inclui Escrituração → processamento CONCLUIDO → autorização PENDENTE →
aprovação pelo Sacador → ATIVA → consulta paginada. Há verificações de isolamento,
recusa, revogação entre páginas, expiração, idempotência e paginação inválida.
A suíte também é executada por `.\gradlew.bat clean build`.
Veja [pré-condições, sequência e limitações](../../docs/autorizacao-consulta.md#entrega-34--validação-vertical).
A aprovação técnica final da 3.4 foi registrada em 13/11/2026; o versionamento autorizado está em `27e950e`.

## Interface conversacional do Agente

O modo web local do ADR 0025 foi integrado à `main` pelo [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78). O aceite operacional com modelos reais segue pendente. Execute com Java 21, Banco DUP com MCP habilitado e Ollama local. Provisione uma conta web e uma credencial de leitura próprias do Agente, com audiência do recurso MCP e os escopos das operações desejadas. O Banco DUP deve provisionar o vínculo para o sujeito dessa credencial. O ambiente do processo do Agente recebe:

| Configuração | Finalidade |
| --- | --- |
| `AGENTE_WEB_USUARIO` e `AGENTE_WEB_SENHA_HASH` | Conta única local com hash BCrypt de custo 10 a 14. |
| `AGENTE_WEB_MCP_ACCESS_TOKEN` | Access token de curta duração para o MCP do Banco DUP. |
| `AGENTE_MCP_RECURSO` | Recurso fixo HTTPS em loopback, padrão `https://127.0.0.1:8080/mcp`. |
| `SERVER_SSL_KEY_STORE` e `SERVER_SSL_KEY_STORE_PASSWORD` | Keystore da interface do Agente e sua senha, provisionados externamente. |
| `SERVER_PORT` | Porta do Agente, padrão `8443`. |

Use um certificado para `127.0.0.1` confiável no navegador. Configure o truststore da JVM do Agente para validar o certificado HTTPS do Banco DUP. Inicie `java -jar JAR_DO_AGENTE --web` e abra `https://127.0.0.1:8443/conversa`, ajustando a porta quando configurada. Para reproduzir com modelo simulado, use a fixture HTTPS e o Chrome headless do roteiro. [Guia do Agente](../../docs/agente-financiamento.md#modo-web-local) · [Roteiro de reprodução](../../docs/evidencias/interface-conversacional/README.md)

Para usar a navegação após um planejamento atendido, habilite a interface de registro na mesma origem HTTPS configurada em `AGENTE_MCP_RECURSO`. Provisione a conta própria do Banco DUP conforme a seção abaixo. O link do Agente abre o caminho fixo `/intencoes`. [Jornada integrada](../../docs/evidencias/interface-conversacional/registro/README.md)

## Registro de intenção de financiamento

O incremento 2 do ADR 0024 foi aprovado em Code Review. Para o piloto com dados fictícios, inicie a API do Banco DUP no perfil `local`, com as duas opções de ativação abaixo. A interface usa acesso direto em `https://127.0.0.1:8080/intencoes`, com certificado cujo SAN inclui `127.0.0.1` e que o navegador reconhece como confiável.

Use um PostgreSQL próprio do Banco DUP e uma role independente para a migration V1. Mantenha o token RDE do Financiador externo à interface. A conta de operador tem login e sujeito estável provisionados no Banco DUP e um hash BCrypt com custo de 10 a 14. Guarde o hash e as credenciais em configuração externa privada. O sujeito do vínculo corresponde ao da conta, enquanto os CNPJs completos e o recibo referenciam a Agenda autorizada no ambiente local.

```yaml
server:
  address: 127.0.0.1
  port: 8080
  ssl:
    enabled: true
    key-store: ${DUP_WEB_TLS_KEY_STORE}
    key-store-password: ${DUP_WEB_TLS_KEY_STORE_PASSWORD}
    key-store-type: PKCS12
spring:
  datasource:
    url: ${DUP_DB_URL}
    username: ${DUP_DB_USUARIO}
    password: ${DUP_DB_SENHA}
financiamento:
  signataria:
    url-base: ${SIGNATARIA_URL_BASE}
    token: ${SIGNATARIA_TOKEN}
    cnpj-financiador: "${DUP_RDE_CNPJ_FINANCIADOR}"
  intencao:
    habilitada: true
    interface-habilitada: true
    contas:
      - usuario: "${DUP_OPERADOR_LOGIN}"
        sujeito: "${DUP_OPERADOR_SUJEITO}"
        senha-hash: "${DUP_OPERADOR_HASH}"
    vinculos:
      - emissor: "urn:banco-dup:operadores-locais"
        sujeito: "${DUP_OPERADOR_SUJEITO}"
        referencia-agenda: Carteira-piloto
        cnpj-financiador: "${DUP_RDE_CNPJ_FINANCIADOR}"
        cnpj-sacador: "${DUP_CNPJ_SACADOR}"
        id-processamento: "${DUP_RECIBO_AGENDA}"
```

Entre, informe os IUDs e as premissas e selecione **Preparar composição**. Após conferir o resultado, guarde a referência da revisão e use **Registrar interesse no financiamento** ou **Cancelar revisão**. Para localizar um registro anterior após novo login, use **Recuperar protocolo** com a mesma Agenda e referência. A sessão expira após 15 minutos de inatividade. A revisão tem vigência própria de 15 minutos. Para desativar somente a interface, defina `financiamento.intencao.interface-habilitada=false`. Para voltar a iniciar sem o datasource e o Flyway do registro, desative também `financiamento.intencao.habilitada`. [ADR 0024](../../docs/adr/0024-registro-de-intencao-de-financiamento.md) · [Fixture e capturas](../../docs/evidencias/registro-intencao-financiamento/README.md)

## OpenAPI e Swagger UI (Entrega 4.1)

Com PostgreSQL ativo e o arquivo ignorado de identidades locais provisionado conforme
o [guia de autorização](../../docs/autorizacao-consulta.md#identidades-e-provisionamento-local), inicie:

```powershell
.\gradlew.bat :duplicata-escritural-signataria-api:bootRun "--args=--spring.profiles.active=local --spring.config.additional-location=optional:file:./.env.signataria.local.yml"
```

`bootRun` usa o diretório do subprojeto: nesse comando, o arquivo ignorado de
identidades deve estar em `duplicata-escritural-signataria-api/.env.signataria.local.yml`.
Não versione o arquivo nem credenciais. A URL e o provisionamento PostgreSQL seguem
as configurações anteriores; nenhum cadastro ou token padrão é acrescentado.

Acesse `http://localhost:8081/swagger-ui.html` (redireciona para a UI) e
`http://localhost:8081/v3/api-docs` (JSON gerado). Esses caminhos e os recursos da
UI são públicos somente em `local`. Os caminhos de negócio continuam protegidos.
No **Authorize**, informe apenas o token opaco fictício do participante, sem `Bearer `.
Não há JWT, emissor de tokens ou autorização implícita pelo Swagger. Fora de `local`,
OpenAPI e UI ficam desabilitados e bloqueados pela segurança.

Teste a documentação e o bloqueio sem perfil local, sem depender do Compose:

```powershell
.\gradlew.bat :duplicata-escritural-signataria-api:test --tests '*OpenApiHttpTests' --tests '*SignatariaApplicationTests'
```

Os testes requerem Docker e usam PostgreSQL/Testcontainers, portas dinâmicas e
identidades aleatórias. Consulte [contratos, limites e evidências](../../docs/escrituracao-manual.md#openapi-3-e-swagger-ui--entrega-41).

## Observabilidade (Entrega 4.2)

Os mesmos comandos de inicialização produzem logs JSON com `service`, `traceId`
e `spanId` quando há contexto. Procure o mesmo trace no Banco DUP e na API da Signatária para
acompanhar uma consulta. O worker usa `processamentoId`, sem continuidade do trace
do recebimento. Não é necessário instalar um coletor.

Na Signatária `local`, `/actuator/metrics` e `/actuator/metrics/{nome}` exigem Bearer
de Sacador ou Financiador provisionado. O Banco DUP mantém apenas `health,info`
expostos por HTTP. Sampling, exportação opcional de traces, nomes dos medidores e
comandos de teste estão no [guia de observabilidade](../../docs/observabilidade.md).

## Prometheus — exposição local (4.4.1 aprovada em Code Review)

A 4.4.1 está aprovada tecnicamente e versionada em `a2dde54` na feature branch
`feat/4.4-monitoramento`, ainda não integrada à `main`. Com a aprovação da 4.4.3,
a 4.4 está completa funcionalmente na feature branch, com os três incrementos
aprovados na revisão consolidada local. O CI remoto ainda não foi validado.

O perfil adicional `monitoramento` mantém as portas 8080/8081, força bind em
`127.0.0.1` e acrescenta somente `GET /actuator/prometheus`, com Basic operacional
independente dos participantes. Use `local,monitoramento` e provisione as
credenciais privadas de cada aplicação conforme o
[guia de observabilidade](../../docs/observabilidade.md#exposição-prometheus-local--entrega-441).
O perfil `local` isolado continua funcionando sem essas credenciais.

O Compose existente permanece somente com PostgreSQL. O Compose complementar
abaixo acrescenta a coleta da 4.4.2, aprovada tecnicamente em Code Review na
feature branch, ainda não integrada à `main`; Grafana é acrescentado pela 4.4.3,
aprovada tecnicamente após inspeção visual manual pelo responsável.

## Coleta Prometheus — Entrega 4.4.2

**Aprovada tecnicamente em Code Review na feature branch, ainda não integrada à `main`.**
Requer Docker Desktop em Linux
containers, Engine disponível e os três executáveis iniciados no Windows com
`local,monitoramento`. O arquivo `docker-compose.monitoramento.yml` é um projeto
Compose separado (`duplicata-monitoramento`): não combine seus arquivos com `-f`
nem use seus comandos para administrar o PostgreSQL.

### Verificar o acesso antes de iniciar a coleta

```powershell
docker context show
docker info --format '{{.OSType}}'
docker version
Get-NetTCPConnection -State Listen -LocalPort 8080,8081,8082 | Select-Object LocalAddress,LocalPort
```

O modo deve ser `linux` e os três listeners devem usar `127.0.0.1`. Provisione
PostgreSQL, participantes Bearer e usuário/hash operacional, e inicie os três
executáveis conforme os guias anteriores. Valide pelo Windows HTTP 401 sem Basic
e 200 com a credencial própria de cada aplicação, com conteúdo Prometheus válido.
Não envie credenciais na primeira sonda do container:

```powershell
foreach ($porta in 8080,8081,8082) {
  "GET /actuator/prometheus HTTP/1.1`r`nHost: host.docker.internal:$porta`r`nConnection: close`r`n`r`n" |
    docker run --rm -i --read-only --cap-drop ALL --security-opt no-new-privileges --user 65534:65534 --entrypoint /bin/busybox postgres:18-alpine nc -w 5 host.docker.internal $porta
}
```

Esse cliente TCP descartável não usa proxy nem recebe segredos. Cada resposta
deve ser HTTP 401 com `WWW-Authenticate: Basic realm="metricas"`. Confira também
DNS (`busybox nslookup host.docker.internal`), o corpo/caminho e a chegada da
requisição à JVM correta (contador HTTP 401 ou logs privados). `localhost` no
container não é o Windows. Em falha, investigue DNS, TCP, proxy e Docker Desktop;
interrompa a coleta para revisão arquitetural se não houver acesso seguro.
Não amplie o bind, abra firewall, crie proxy na LAN ou desative autenticação.

### Provisionar arquivos privados

O Prometheus precisa da **senha original**, correspondente ao BCrypt externo da
aplicação. Gere pares independentes pelo procedimento da
[4.4.1](../../docs/observabilidade.md#geração-de-credenciais-locais).
Os quatro arquivos abaixo não têm exemplos funcionais nem valores padrão.
Confira a exclusão do Git **antes de criá-los**:

```powershell
git check-ignore infra/local/.env.monitoramento/financiamento.usuario infra/local/.env.monitoramento/financiamento.senha infra/local/.env.monitoramento/signataria.usuario infra/local/.env.monitoramento/signataria.senha
```

Os quatro caminhos devem aparecer na saída (regra existente `.env.*`). Pare se
algum não estiver ignorado. Em sessão PowerShell privada, sem transcrição:

```powershell
$pastaMetricas = Join-Path (Get-Location) 'infra/local/.env.monitoramento'
$destinosMetricas = @(
  $pastaMetricas
  (Join-Path $pastaMetricas 'financiamento.usuario')
  (Join-Path $pastaMetricas 'financiamento.senha')
  (Join-Path $pastaMetricas 'signataria.usuario')
  (Join-Path $pastaMetricas 'signataria.senha')
)
foreach ($destino in $destinosMetricas) {
  if (Test-Path -LiteralPath $destino -ErrorAction Stop) {
    throw 'Provisionamento inicial abortado: pasta ou arquivo privado ja existe. Use o procedimento de rotacao deliberada.'
  }
}
New-Item -ItemType Directory -Path $pastaMetricas -ErrorAction Stop | Out-Null
$identidadeLocal = [Security.Principal.WindowsIdentity]::GetCurrent().Name
icacls $pastaMetricas /inheritance:r /grant:r ($identidadeLocal + ':(OI)(CI)F') 'SYSTEM:(OI)(CI)F' | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Nao foi possivel restringir a pasta privada' }
foreach ($aplicacao in 'financiamento','signataria') {
  $credencialMetricas = Get-Credential -Message "Credencial operacional de $aplicacao"
  [IO.File]::WriteAllText((Join-Path $pastaMetricas "$aplicacao.usuario"), $credencialMetricas.UserName, [Text.UTF8Encoding]::new($false))
  [IO.File]::WriteAllText((Join-Path $pastaMetricas "$aplicacao.senha"), $credencialMetricas.GetNetworkCredential().Password, [Text.UTF8Encoding]::new($false))
}
Remove-Variable credencialMetricas
```

O provisionamento inicial aborta antes de criar ou gravar qualquer destino se
a pasta privada ou algum dos quatro arquivos já existir. Não remova essa guarda
para reutilizar o exemplo como rotação.

**Rotação deliberada:** planeje separadamente a atualização da senha do job e do
hash BCrypt externo da respectiva aplicação, preservando ACL e acesso somente
leitura no container. Reinicie a aplicação com o novo hash, confirme o retorno
do target a `UP` e mantenha a outra credencial independente. Não execute o
procedimento inicial sobre um provisionamento existente.

Não use `Get-Content`, `cat` ou inspeção de
ambiente para publicar esses arquivos. Não coloque senhas em comandos, URLs,
logs compartilhados, commits ou relatórios. Esses secrets Compose são arquivos
locais em texto claro, montados somente para leitura; não são um cofre criptografado.

### Validar, iniciar e consultar

```powershell
docker compose -f infra/local/docker-compose.monitoramento.yml config --quiet
docker compose -f infra/local/docker-compose.monitoramento.yml run --rm --no-deps --entrypoint /bin/promtool prometheus check config /etc/prometheus/prometheus.yml
docker compose -f infra/local/docker-compose.monitoramento.yml up -d prometheus
curl.exe --noproxy '*' --fail http://127.0.0.1:9090/-/ready
curl.exe --noproxy '*' --fail http://127.0.0.1:9090/api/v1/targets
curl.exe --noproxy '*' --fail --get --data-urlencode 'query=up' http://127.0.0.1:9090/api/v1/query
```

Use `http://127.0.0.1:9090/targets` ou a API. Com os três executáveis no perfil
`monitoramento`, `banco-dup`, `signataria` e `signataria-worker` devem ter
`health=up`, `lastError` vazio e `up=1`. Aguarde até dois intervalos de coleta
após inicialização/recuperação. Não exponha a UI/API do Prometheus à LAN: ela não
possui autenticação neste ambiente local.

| Configuração | Valor |
|---|---|
| Imagem oficial fixa | `prom/prometheus:v3.13.5` |
| Processo | UID/GID `65534:65534`, sem privilégios/capabilities adicionais |
| Publicação no Windows | `127.0.0.1:9090:9090` |
| Rede | Bridge própria `duplicata-monitoramento_monitoramento` |
| Volume de séries | `duplicata-monitoramento_prometheus-data` → `/prometheus` |
| Configuração somente leitura | `infra/local/prometheus/prometheus.yml` → `/etc/prometheus/prometheus.yml` |
| Coleta / timeout | 15s / 5s |
| Jobs / targets | `banco-dup` → `host.docker.internal:8080`, `signataria` → `host.docker.internal:8081`, `signataria-worker` → `host.docker.internal:8082` |
| Caminho | `/actuator/prometheus`, sem seguir redirecionamentos |
| Basic por job | `username_file` e `password_file` próprios em `/run/secrets/` |
| Labels estáticos | `aplicacao` e `ambiente=local`, além de `job`/`instance` |

O processo não precisa de root para ler os arquivos; `promtool` deve passar
executado pelo próprio serviço. No Windows, a projeção de permissões de bind
mounts é do Docker Desktop; valide novamente ao trocar de ambiente. O servidor
Prometheus escuta na rede interna do container; somente a publicação no host é
loopback. Isso não torna a rede Docker uma fronteira contra administradores do host.

Para parar temporariamente ou remover somente o container/rede de monitoramento:

```powershell
docker compose -f infra/local/docker-compose.monitoramento.yml stop prometheus
docker compose -f infra/local/docker-compose.monitoramento.yml start prometheus
# Alternativa: remove container/rede, preservando as series no volume
docker compose -f infra/local/docker-compose.monitoramento.yml down
```

Não use `down -v`: isso apaga o histórico de séries. O PostgreSQL e seu volume
não são alterados por esses comandos. Encerre as aplicações em seus terminais
separadamente. O build e os dez testes verticais não dependem deste Compose nem
de arquivos de credenciais operacionais. Consulte
[métricas, testes negativos e limitações](../../docs/observabilidade.md#coleta-prometheus--entrega-442).

## Grafana — Entrega 4.4.3

**Aprovada tecnicamente após inspeção visual manual pelo responsável.** A 4.4 está
completa funcionalmente na feature branch, ainda não integrada à `main`, com
revisão consolidada local aprovada. O mesmo Compose acrescenta somente Grafana
OSS 13.3.1; o serviço Prometheus e o Compose PostgreSQL permanecem preservados.

O responsável confirmou os dois dashboards funcionando corretamente; a inspeção
não foi realizada pelo Computer Use. Permanecem aprovadas as 28 consultas PromQL,
os seis testes nativos e os 324 testes Gradle (125 do Banco DUP, 199 da Signatária,
incluindo dez verticais), sem falhas, erros ou ignorados. Após nova validação local,
os seis testes PromQL foram integrados ao workflow existente, no job obrigatório
`Build e testes` (`build-test`), com `promtool` da imagem `prom/prometheus:v3.13.5`,
sem secrets ou serviços. O histórico Gradle foi preservado, sem repetir o build
nesta mudança de workflow/documentação. O CI remoto ainda não foi validado e
a entrega não está integrada à `main`.

### Senha administrativa inicial

Primeiro provisione os quatro arquivos Prometheus e a pasta com ACL privada
conforme a 4.4.2. O novo arquivo abaixo é independente de Basic/Bearer de negócio.
Confira a exclusão do Git antes de criá-lo:

```powershell
git check-ignore infra/local/.env.monitoramento/grafana-admin.senha
```

Se o caminho não aparecer, interrompa. Execute em sessão privada sem transcrição:

```powershell
$pastaMetricas = Join-Path (Get-Location) 'infra/local/.env.monitoramento'
$arquivoGrafana = Join-Path $pastaMetricas 'grafana-admin.senha'
if (-not (Test-Path -LiteralPath $pastaMetricas -PathType Container)) {
  throw 'Provisione primeiro a pasta privada e os secrets da 4.4.2'
}
if (Test-Path -LiteralPath $arquivoGrafana) {
  throw 'Destino ja existe; nao sobrescrever. Use rotacao deliberada.'
}
$bytesGrafana = New-Object byte[] 32
$rngGrafana = [Security.Cryptography.RandomNumberGenerator]::Create()
try { $rngGrafana.GetBytes($bytesGrafana) } finally { $rngGrafana.Dispose() }
$senhaGrafana = [Convert]::ToBase64String($bytesGrafana).TrimEnd('=').Replace('+','-').Replace('/','_')
$streamGrafana = [IO.File]::Open($arquivoGrafana, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
$writerGrafana = [IO.StreamWriter]::new($streamGrafana, [Text.UTF8Encoding]::new($false))
try { $writerGrafana.Write($senhaGrafana) } finally { $writerGrafana.Dispose() }
Remove-Variable senhaGrafana,bytesGrafana
```

`CreateNew` também impede sobrescrita em corrida. O arquivo herda a ACL privada
da pasta; não há senha padrão no YAML. Ele é montado somente leitura, legível
pelo UID 472 do Grafana. O entrypoint exige arquivo regular com conteúdo não
branco antes do
suporte oficial `GF_SECURITY_ADMIN_PASSWORD__FILE`; a guarda também impede
fallback se o Docker transformar caminho ausente em diretório.

### Iniciar e acessar

Os três executáveis continuam no Windows em `local,monitoramento`. Execute:

```powershell
docker compose -f infra/local/docker-compose.monitoramento.yml config --quiet
docker compose -f infra/local/docker-compose.monitoramento.yml up -d prometheus grafana
curl.exe --noproxy '*' --fail http://127.0.0.1:3000/api/health
```

Acesse `http://127.0.0.1:3000`, usuário **operador-grafana**, com a senha do arquivo
privado. Consulte-a somente em ferramenta local privada, sem copiar para logs,
histórico compartilhado, JSONs ou relatórios. A API de health é pública; dashboards
e APIs de dados exigem autenticação. Acesso anônimo e cadastro público estão
desabilitados, assim como telemetria de uso, verificações externas de atualização
e pré-instalação de plugins. Não foram adicionados plugins externos.

Na pasta **Duplicata local**, abra:

- `http://127.0.0.1:3000/d/duplicata-saude` — Saúde e integração;
- `http://127.0.0.1:3000/d/duplicata-operacoes` — Operações de Duplicatas.
- `http://127.0.0.1:3000/d/duplicata-observabilidade-ia` — Observabilidade de IA.

Os arquivos `grafana/provisioning/datasources/prometheus.yml` e
`grafana/provisioning/dashboards/duplicata.yml` provisionam o datasource de UID
`duplicata-prometheus` (`http://prometheus:9090`) e os dashboards JSON em
`grafana/dashboards/`. Não há importação manual, acesso SQL ou token de participante.
As definições são mantidas no Git; edição pela UI está desabilitada para evitar
divergência. O volume `duplicata-monitoramento_grafana-data` preserva o SQLite,
contas e preferências; as séries continuam no volume separado do Prometheus.

O dashboard de IA lê capturas OpenMetrics em uma TSDB descartável com o mesmo
provisionamento. Use o replay individual para as métricas da JVM e o consolidado
para os contadores de bloqueio das fixtures. [Replay de uma captura](../../docs/observabilidade-ia.md#replay-de-uma-captura) ·
[Consolidação dos guardrails](../../docs/evidencias/guardrails/consolidacao.md#reprodução)

### Rotação deliberada com volume persistente

A senha inicial é gravada no banco do Grafana somente na criação original.
Alterar o arquivo `__FILE` e reiniciar **não** altera a senha de uma conta já
existente. Troque-a conscientemente pela UI autenticada e atualize o arquivo
privado, ou use o CLI oficial com a nova senha por stdin, nunca por argumento:

```powershell
# Depois de atualizar deliberadamente o arquivo privado com a nova senha
$arquivoGrafana = Join-Path (Get-Location) 'infra/local/.env.monitoramento/grafana-admin.senha'
[IO.File]::ReadAllText($arquivoGrafana) | docker compose -f infra/local/docker-compose.monitoramento.yml exec -T grafana grafana cli --homepath /usr/share/grafana --config /etc/grafana/grafana.ini admin reset-admin-password --password-from-stdin
```

O CLI atualiza o banco no volume. Valide um novo login e encerre sessões antigas;
não remova o volume para trocar a senha. O procedimento inicial não é rotação.

### Verificar e encerrar

Confirme os dois targets `UP` em `http://127.0.0.1:9090/targets`. No Grafana, a
API autenticada `/api/datasources/uid/duplicata-prometheus/health` deve retornar
`status=OK`; `/api/search?type=dash-db` deve listar os três dashboards e
`/api/dashboards/uid/{uid}` deve informar `meta.provisioned=true`. A execução dos
painéis é verificável por `/api/ds/query`. HTTP 200 de `/api/health` isolado não
comprova o datasource nem os gráficos.

```powershell
$validacaoGrafana = Join-Path (Get-Location) 'infra/local/grafana/tests'
docker run --rm --network none --mount "type=bind,source=$validacaoGrafana,target=/validacao,readonly" --entrypoint /bin/promtool prom/prometheus:v3.13.5 test rules /validacao/indicadores.test.yml
docker compose -f infra/local/docker-compose.monitoramento.yml stop grafana prometheus
docker compose -f infra/local/docker-compose.monitoramento.yml start prometheus grafana
```

Não use `down -v`. Reiniciar Grafana preserva o banco e recarrega os arquivos
provisionados; reiniciar Prometheus preserva as séries. Se uma aplicação parar,
`up` cai; após retomá-la em `local,monitoramento`, aguarde dois intervalos de
scrape. Sem operações recentes ou com menos de 20 consultas bem-sucedidas/15min,
o p95 fica sem dados. O build não requer nenhum desses backends.

Os listeners Windows 3000/8080/8081/9090 devem continuar em `127.0.0.1`. HTTP e
secrets em arquivos são uma solução exclusivamente local, com host/Docker
confiáveis. Não publique em LAN. Definições, consultas, ensaios e limitações:
[Grafana e confiabilidade](../../docs/observabilidade.md#grafana-e-confiabilidade--entrega-443).
