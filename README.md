# Plataforma de Financiamento de Duplicatas Escriturais

[![CI](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/workflows/ci.yml?query=branch%3Amain)

Antecipar recebíveis exige identificar as Duplicatas Escriturais, obter acesso autorizado aos dados e avaliar as candidatas a financiamento. Esta plataforma experimental simula essas etapas da perspectiva do **Banco DUP**, um Agente Financiador, integrado a uma **Signatária simulada**.

- **Negócio e produto** — [Jornada da Duplicata](#negócio-e-produto) e [Wiki do projeto](https://github.com/Lildtz/duplicata-escritural-financiamento/wiki).
- **Recrutadores e gestores** — [Desafios de engenharia e evidências](#recrutadores-e-gestores).
- **Engenharia e arquitetura** — [Fronteiras e tecnologias](#engenharia-e-arquitetura), [visões de arquitetura](docs/arquitetura.md), [ADRs](docs/adr/README.md), [execução e testes](#execução-e-testes) e [roadmap](docs/roadmap.md).

## Negócio e produto

O Sacador solicita à Signatária a Escrituração da Duplicata associada a uma venda ou prestação de serviço. O Sacado é o devedor identificado na Duplicata. O Financiador obtém autorização para consultar os dados e avalia as candidatas a crédito segundo suas próprias regras.

```mermaid
flowchart LR
    accTitle: Jornadas de Escrituração, consulta legada e Agenda RDE no simulador
    sacador["Sacador"] -->|"Escrituração Manual"| escrituracao["Escrituração durável e IUD simulado"]
    sacador -->|"Decisão ou revogação"| legado["Autorização e consulta legadas"]
    banco["Banco DUP"] -->|"Solicita autorização e consulta por REST"| legado
    sacador -->|"Aceita, recusa ou solicita Opt-out"| optin["Opt-in e Opt-out RDE locais"]
    financiador["Financiador no contrato RDE local"] -->|"Informa Opt-in ou solicita Opt-out"| optin
    financiador -->|"Solicita e consulta Agenda"| agenda["Agenda Online"]
    optin -->|"Concessão original vigente"| agenda
    subgraph signataria["Signatária simulada"]
        escrituracao
        legado
        optin
        agenda
    end
    banco --> analise["Seleção nominal e simulação de desconto"]
    agenda -->|"Fotografia RDE autorizada"| analise
    analise -.-> futuro["Planejado · contratação"]
```

A Signatária recebe e processa Escrituração Manual de forma durável, atribui IUD simulado e oferece dois fluxos locais de autorização. No **legado**, o Banco DUP solicita autorização e consulta Duplicatas por página. No **RDE simulado**, o Financiador usa o Opt-in original para solicitar e consultar uma Agenda Online, que preserva uma fotografia dos itens materializados. O Opt-out efetivado bloqueia novos acessos. [Autorização legada](docs/autorizacao-consulta.md) · [Opt-in e Opt-out](docs/opt-in-rde.md) · [Agenda Online](docs/agenda-online.md)

**Carteira da Agenda.** A Signatária expõe o resumo da Carteira e a busca por IUD com medidas da fotografia. No Banco DUP, a 5.4.7 disponibiliza o adapter RDE ao lado do legado. A 5.4.8 integra a jornada interna do Financiador, com retomada por recibo e leitura da fotografia por Agenda, Carteira e IUD. [Jornada RDE](docs/adapter-rde-banco-dup.md#jornada-do-financiador) · [Consultas de Carteira](docs/agenda-online.md#consultas-de-carteira)

**Simulação de desconto.** O Banco DUP seleciona IUDs de uma fotografia autorizada e simula, em Java, a antecipação sobre saldo remanescente comprovado. A simulação interna calcula o encargo e o IOF-Crédito e estima o líquido quando a tarifa é conhecida e as premissas são suficientes. A concessão de crédito e a contratação são evoluções próprias. [ADR 0012](docs/adr/0012-simulacao-de-desconto-de-duplicatas.md) · [Validação vertical](docs/roadmap.md#simulação-de-desconto-de-duplicatas-escriturais)

O Banco DUP possui [elegibilidade experimental](docs/elegibilidade-duplicatas.md), [concentração nominal por Sacado](docs/concentracao-nominal-por-sacado.md), [Histórico de Liquidações](docs/historico-liquidacoes.md) e [exposição de crédito contratada](docs/exposicao-credito-contratada.md). Concentração, liquidações e exposição usam posições simuladas. A disponibilidade permanece uma avaliação interna da Signatária. Valor de face, disponibilidade registral e decisão de crédito têm significados distintos.

### Planejamento de financiamento

Integrado à `main` pelo PR #70, o planejamento compara em Java combinações de até dez Duplicatas identificadas pelo usuário em uma única fotografia autorizada. Estima o líquido após desconto, IOF e tarifa e aplica os limites informados de concentração nominal por Sacado e vencimento individual. O resultado é uma simulação histórica para apoiar a análise financeira. [ADR 0021](docs/adr/0021-planejamento-inteligente-de-financiamento.md)

**Objetivo financeiro atingido no exemplo fictício.** Líquido estimado de **R$ 387,50** para uma meta de **R$ 380,00**, com excedente de **R$ 7,50**.

![Objetivo atingido na fotografia fictícia de 10/06/2026, com líquido de R$ 387,50 para uma meta de R$ 380,00](docs/evidencias/planejamento-financiamento/atendido.png)

O exemplo seleciona três das cinco Duplicatas consultadas. A Carteira da fotografia contém seis. A evidência distingue a Duplicata inelegível por vencimento da elegível que ficou fora da composição. [Cinco cenários e reprodução](docs/evidencias/planejamento-financiamento/README.md) · [Execução da CLI](docs/agente-financiamento.md#planejamento-de-financiamento)

**Leitura do resultado na CLI.** O incremento 1 do ADR 0023, integrado à main pelo PR #74, oferece `--resumo` para simulação, planejamento e seleção automática. O texto explica o desfecho, os valores disponíveis e o alcance da consulta em linguagem de negócio. [Uso na CLI](docs/agente-financiamento.md#resumo-de-negócio-optativo) · [Quatro exemplos fictícios](docs/evidencias/explicabilidade-financeira/README.md)

![Meta de R$ 800,00, melhor líquido admissível no recorte de R$ 486,87 e falta de R$ 313,13](docs/evidencias/explicabilidade-financeira/planejamento-insuficiente.png)

**Registro de intenção de financiamento.** O incremento 2 do ADR 0024 oferece uma interface web local e optativa para preparar e revisar a composição e registrar o interesse de análise posterior. A confirmação explícita gera um protocolo no Banco DUP e pode ser repetida para recuperar o mesmo registro. O registro de interesse não representa contratação, aprovação de crédito, reserva de Duplicatas ou liberação de recursos. Os incrementos 1 e 2 foram integrados à main pelo [PR #76](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/76). A CI pós-merge aprovou **Build e testes** e as três imagens da revisão foram publicadas no GHCR. [Integração e publicação](docs/adr/0024-registro-de-intencao-de-financiamento.md#integração-e-publicação) [ADR 0024](docs/adr/0024-registro-de-intencao-de-financiamento.md) · [Interface real e roteiro de reprodução](docs/evidencias/registro-intencao-financiamento/README.md)

![Revisão de duas Duplicatas fictícias com líquido estimado de R$ 19.745,08 e a ação Registrar interesse no financiamento](docs/evidencias/registro-intencao-financiamento/revisao.png)

O exemplo mostra quanto faltou para a meta na fotografia e nas Duplicatas consultadas. Os outros cenários mostram líquido calculado, antecipação com tarifa desconhecida e consulta bloqueada.

## Recrutadores e gestores

- **Integração entre aplicações independentes.** Contrato REST legado com identidade provisionada, timeouts, falhas tipadas e testes verticais com API e Worker da Signatária em JVMs próprias.
- **Consistência sob falhas.** Recebimento idempotente, fila durável em PostgreSQL, reserva, proteção contra execução obsoleta, retentativas limitadas e recuperação após reinício.
- **Autorização concorrente.** Leitura e materialização da Agenda coordenadas com Opt-out em transações PostgreSQL. A fotografia permanece vinculada à concessão original.
- **Evidências de engenharia.** Testes unitários, HTTP e PostgreSQL/Testcontainers, logs estruturados, métricas, tracing, CI e publicação automatizada de imagens.

O [PR #14](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/14) integrou a Agenda Online à `main` em `68b937e`, com quatro rotas HTTP locais e a migration V9. A V8 já integra o IUD simulado e preserva os UUIDs usados pelo legado. O marco da Agenda tem 1.054 testes Java e seis casos PromQL aprovados. As duas imagens foram publicadas no GHCR. O deployment remoto está postergado. [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48310824235) · [Publicação das imagens](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48311586864) · [Histórico de entregas](docs/roadmap.md)

### Evidência de portfólio — IA assistida no financiamento

O modo automático sugere uma simulação ou um planejamento a partir do pedido e apresenta as premissas para confirmação humana. O [PR #72](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/72) integrou a entrega à `main`, com CI pós-merge aprovada e publicação no GHCR concluída.

**Terra v4: 36/36 critérios atendidos na matriz completa.** Nos 16 casos em comum, o Terra apresentou três propostas adicionais com premissas fiéis. O custo estimado foi 10,35 vezes maior e a mediana de jornada, 1,91 vez mais longa. As propostas da avaliação foram canceladas antes da confirmação financeira. A cobertura do Luna ficou em 16 das 36 observações planejadas, e o ensaio com Ollama real segue pendente. [Evolução das avaliações](docs/evidencias/orquestracao-financeira/README.md#evolução-das-avaliações) · [Guia do piloto](docs/agente-financiamento.md#piloto-assistido-com-terra)

[![Painel consolidado do Terra e do Luna com qualidade, consistência, bloqueios, latência e custo.](docs/evidencias/orquestracao-financeira/avaliacao-auto-v4-terra-operacional.png)](docs/evidencias/orquestracao-financeira/avaliacao-auto-v4-terra-operacional.png)

[Glossário do projeto](docs/glossario.md)

## Engenharia e arquitetura

| Em uso | Justificativa no projeto |
| --- | --- |
| Java 21, Spring Boot e Gradle Wrapper | Regras críticas determinísticas, composição das aplicações e build reproduzível. |
| HTTP REST, `RestClient` e OpenAPI | Fronteira entre instituições, adapter com modelos próprios e contratos locais consultáveis. |
| PostgreSQL, JPA/JDBC e Flyway | Fonte de verdade da Signatária, transações, locks e evolução versionada do schema. |
| Docker, Testcontainers, GitHub Actions e GHCR | Ambiente reproduzível, testes de integração, CI e distribuição de imagens. |
| Actuator, Micrometer, OpenTelemetry, Prometheus e Grafana | Diagnóstico, correlação e monitoramento local com perfis de acesso próprios. |

O monorepo produz o executável do Banco DUP e os executáveis API e Worker da Signatária. A API atende o Banco DUP por HTTP. O Worker executa as filas duráveis, o relay e o consumidor do piloto Kafka. API e Worker usam a biblioteca de processamento e o PostgreSQL da própria Signatária. Roteamento e interoperabilidade ficam fora das responsabilidades do Banco DUP. [ADRs](docs/adr/README.md) · [Processamento durável](docs/processamento-assincrono-escrituracao.md) · [Observabilidade](docs/observabilidade.md)

**Separação da Signatária.** API e Worker foram integrados à `main` com aceite operacional aprovado e imagens próprias no GHCR. O deployment remoto segue postergado. [Encerramento do ADR 0007](docs/adr/0007-topologia-operacional-api-worker.md#encerramento-e-aceite-operacional)

**Piloto Kafka.** A Escrituração da Signatária dispõe de disparo local optativo por Transactional Outbox. O PostgreSQL continua responsável pelas tentativas e pela recuperação. [Ambiente local](infra/local/README.md#piloto-kafka-da-escrituração)

**MCP de Financiamento.** Transporte local protegido, ferramenta `simular_desconto_duplicatas` e autorização por Financiador, Sacador e Agenda integrados à `main`. [ADR 0013](docs/adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md)

**Agente de Financiamento.** A CLI interpreta o pedido, confirma as premissas com o usuário e chama a ferramenta MCP do Banco DUP. Ollama é o padrão. OpenAI exige habilitação explícita para o piloto com dados fictícios. A seleção foi integrada à `main` pelo PR #56, com CI pós-merge aprovada. Os ensaios OpenAI do ADR 0018 registraram resultados com dados fictícios. [ADR 0015 e evidências](docs/adr/0015-provedores-llm-agente-financiamento.md#integração-publicação-e-aceite-operacional) · [Execução local](docs/agente-financiamento.md)

O modo web local do Agente foi integrado à `main` pelo [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78). O operador pode revisar premissas, simular, retomar a última simulação confirmada, planejar e seguir para o registro independente de interesse no Banco DUP. A CI pós-merge foi aprovada e as imagens da plataforma foram publicadas no GHCR. As capturas usam modelo simulado. O aceite operacional com modelos reais segue pendente. [ADR 0025](docs/adr/0025-interface-conversacional-do-agente-financiamento.md) · [Jornada e reprodução](docs/evidencias/interface-conversacional/README.md)

**Sessão financeira.** Integrada à `main` pelo PR #62. A CLI retoma as últimas premissas por comando explícito, preserva Agenda e IUDs e exige nova confirmação. O ensaio OpenAI com MCP HTTPS verificou a retomada. O limite da janela segue pendente. [Execução da sessão](docs/agente-financiamento.md#sessão-financeira-interativa) · [Entrega do ADR 0017](docs/adr/0017-memoria-conversacional-do-agente-financiamento.md#integração-e-aceite-operacional)

**Consulta regulatória.** Busca lexical offline em evidências regulatórias sobre Opt-in, Opt-out e Agenda Online, com busca semântica e síntese locais optativas. A CLI do agente oferece consulta explícita por MCP stdio. Os três incrementos estão na `main` pelo PR #60, com aceite operacional dos modelos reais pendente. [Execução e fontes](docs/consulta-regulatoria.md) · [Encerramento do ADR 0016](docs/adr/0016-consulta-regulatoria-local.md#encerramento-da-entrega)

**Avaliações de IA.** O PR #64 integrou o ADR 0018 com avaliações determinísticas do agente e do RAG regulatório. A CI usa modelos simulados. Os ensaios reais com OpenAI e MCP HTTPS verificaram simulação confirmada, retomada e equivalência com o pedido completo. Um ensaio focado confirmou a abstenção após ajuste do prompt. OpenAI exige autorização, dados fictícios e limites prévios de chamadas, tokens e custo. O roteiro financeiro com Ollama e o aceite da busca semântica e da síntese regulatória seguem pendentes. [Resultados e política de custo](docs/adr/0018-ai-evals-reproduziveis.md)

**Publicação no GHCR.** A CI pós-merge do ADR 0023 passou e as três imagens da plataforma foram publicadas. [Registro de publicação](docs/continuous-delivery.md#publicação-no-merge-do-adr-0023)

**Histórico da recuperação no GHCR.** A publicação das três imagens foi concluída no merge do ADR 0019. Nesta revisão, a API do Banco DUP e o Worker da Signatária voltaram a ser publicados, após a publicação parcial do ADR 0018. A causa das falhas anteriores permanece indeterminada. [Histórico da publicação](docs/continuous-delivery.md#recuperação-da-publicação-no-merge-do-adr-0019)

**Recuperação anterior do GHCR.** O PR #58 recuperou a publicação das três imagens da plataforma. O aceite operacional confirmou os digests da API do Banco DUP e do par API/Worker da Signatária para a mesma revisão e tentativa de CI. [Evidências de Continuous Delivery](docs/continuous-delivery.md#aceite-operacional-da-recuperação-do-ghcr)

A inteligência artificial não executará regras financeiras críticas. O agente atuará na interpretação, no planejamento, na orquestração de ferramentas e na explicação dos resultados. Autorização, elegibilidade, cálculos financeiros, limites, validações e alterações de estado permanecerão sob responsabilidade de código determinístico.

**Limites atuais.** A análise é experimental, o IUD tem unicidade local e o valor nominal da Duplicata é distinto do saldo disponível para financiamento. Os contratos públicos da B3 orientam o subconjunto simulado. Os schemas oficiais restritos seguem sem verificação e a plataforma opera sem integração real ou homologação com B3 ou Núclea. [Referências e lacunas do contrato](docs/opt-in-rde.md#lacunas-contratuais-remanescentes)

## Execução e testes

Baseline: Java 21, Spring Boot 4.1.x e Gradle Wrapper 9.8. Docker é necessário para os testes PostgreSQL/Testcontainers. Execute na raiz:

```powershell
.\gradlew.bat clean build
git diff --check
git status --short
```

A API da Signatária usa a porta 8081, o Worker usa 8082 em loopback e o Banco DUP usa 8080. O [guia local](infra/local/README.md) cobre a migration pontual e a inicialização. As identidades são provisionadas na API conforme o [guia de autorização](docs/autorizacao-consulta.md#identidades-e-provisionamento-local).

A integração exige o perfil `local` em ambas as aplicações e um Bearer cujo hash esteja provisionado na Signatária com o `financiador-id` do Banco DUP. O token permanece somente no ambiente do Financiamento; não existe credencial padrão ou identidade por CNPJ em header.

O provisionamento define a identidade utilizada: um token válido de outro Financiador fará a aplicação atuar como aquele participante. Antes de consultar duplicatas, confira a associação do hash e o `financiadorId` retornado pela solicitação/consulta de autorização, conforme o [guia de provisionamento](docs/autorizacao-consulta.md#conexão-e-identidade-local). Essa conferência não substitui a autorização remota em cada página.

| Variável do Financiamento | Padrão / requisito |
|---|---|
| `SIGNATARIA_URL_BASE` | `http://localhost:8081`; HTTPS ou HTTP em loopback, sem caminho/query/credenciais |
| `SIGNATARIA_TOKEN` | Obrigatória no perfil `local`; token do Financiador beneficiário |
| `SIGNATARIA_TIMEOUT_CONEXAO` | `2s` |
| `SIGNATARIA_TIMEOUT_LEITURA` | `5s` |

Com o token provisionado de forma privada na variável de ambiente `SIGNATARIA_TOKEN`:

```powershell
.\gradlew.bat :duplicata-escritural-financiamento-api:bootRun "--args=--spring.profiles.active=local"
```

Sem perfil `local`, o Banco DUP mantém apenas o bootstrap/Actuator, sem ativar a integração. Configuração local ausente ou inválida impede a inicialização. Health checks: `http://localhost:8080/actuator/health` e `http://localhost:8081/actuator/health`.

Os casos de uso são beans de aplicação, sem novos endpoints no Banco DUP nesta entrega. O adapter consome POST `/api/v1/autorizacoes-consulta`, GET `/api/v1/autorizacoes-consulta/{id}` e GET `/api/v1/autorizacoes-consulta/{id}/duplicatas?pagina=0&tamanho=50`. Aprovação continua sendo responsabilidade do Sacador na Signatária.

Consulte [contratos, falhas e limites da integração 3.3](docs/autorizacao-consulta.md#entrega-33--integração-http-do-banco-dup). A paginação é repassada por chamada, sem cache ou retry da aplicação. A autorização é revalidada remotamente em cada página. `valorNominal` não é saldo financiável; `consultadaEm` é uma referência local, sem snapshot entre páginas. O escopo é `LOCAL_SIMULADO`, sem equivalência com Agenda regulatória, Registro, IUD ou disponibilidade financeira.

Os testes da 3.3 exercitam o adapter com respostas simuladas e HTTP descartável do JDK, incluindo configuração, Bearer, falhas e timeouts. A 3.4 introduziu a Signatária real com PostgreSQL descartável. Com o ADR 0007, o teste executa a migration pontual, inicia API e Worker em processos independentes e aguarda a readiness de ambos. O Banco DUP usa seu contexto Spring no perfil `local`, sem servidor de entrada, e chama o `RestClient` real.

Para executar somente o fluxo vertical, com Java 21 e Docker disponíveis:

```powershell
.\gradlew.bat :duplicata-escritural-financiamento-api:test --tests '*FluxoConsultaAutorizadaVerticalTests'
```

O Wrapper gera os bootJARs da API e do Worker da Signatária. O teste provisiona participantes, tokens aleatórios e portas dinâmicas, recebe Escriturações Manuais e aguarda seu processamento antes de solicitar/aprovar autorizações e consultar páginas. Não requer Compose, configuração manual de credenciais ou dados preexistentes. A suíte também integra o `clean build`. Veja [sequência, cenários e limites da validação vertical](docs/autorizacao-consulta.md#entrega-34--validação-vertical).

## OpenAPI e Swagger UI locais

Na Signatária com perfil `local` e identidades provisionadas conforme o [guia local](infra/local/README.md), acesse `http://localhost:8081/swagger-ui.html` ou `http://localhost:8081/v3/api-docs`. A documentação é pública somente nesse perfil; os endpoints de negócio continuam exigindo Bearer opaco e os papéis corretos. Em **Authorize**, informe apenas um token fictício provisionado pelo administrador local, sem o prefixo `Bearer`.

O JSON é gerado dos controllers/DTOs existentes, sem especificação estática versionada. O Banco DUP não recebe springdoc nem endpoints novos. Consulte [contratos, erros, segurança e testes da documentação](docs/escrituracao-manual.md#openapi-3-e-swagger-ui--entrega-41).

## Observabilidade fundamental

Os três executáveis produzem logs JSON Logstash com serviço e, quando há contexto,
`traceId`/`spanId`. O Banco DUP usa o builder autoconfigurado do `RestClient` para
propagar W3C até a Signatária. Observations medem operações e classificam falhas;
transições do worker são registradas após commit e correlacionadas pelo ID do
processamento, sem continuidade automática do trace através do banco/agendador.

Em `local`, a Signatária disponibiliza `/actuator/metrics` somente com Bearer de
participante provisionado. O Banco DUP mantém `health,info` por HTTP; seus testes
usam `MeterRegistry`. Não é necessário instalar coletor: exportação OTLP de traces
não tem endpoint padrão e envio de métricas OTLP está desabilitado. Sampling é
configurável por `TRACING_SAMPLING_PROBABILITY` (local `1.0`, demais perfis `0.1`).

Veja [métricas, segurança, configuração OTLP e testes de observabilidade](docs/observabilidade.md).
A suíte vertical reutiliza a infraestrutura da 3.4 e um receptor OTLP efêmero para
verificar os spans das duas JVMs. A coleta Prometheus da 4.4.2 está aprovada em Code Review;
os dashboards e indicadores da 4.4.3 estão aprovados tecnicamente, com inspeção visual
manual confirmada pelo responsável.

Validação final da 4.2: 277 testes aprovados, incluindo dez verticais, sem falhas, erros
ou ignorados. Três execuções independentes adicionais do teste OTLP passaram. Foram
aprovados os ajustes de robustez do diagnóstico JDBC e da espera de spans no
Awaitility. Na 4.2, nenhum backend externo de monitoramento foi validado. A entrega
4.4 está integrada à `main` pelo PR #3, com CI pós-merge aprovado.

## Exposição Prometheus local — Entrega 4.4.1

Aprovada tecnicamente e em Code Review, versionada inicialmente em `a2dde54` e
integrada à `main` pelo PR #3. As duas aplicações acrescentam
`GET /actuator/prometheus` somente com `local,monitoramento`, bind em
`127.0.0.1` e HTTP Basic operacional exclusivo.
Cada aplicação exige usuário e hash BCrypt externos, independentes dos Bearers
de Sacador/Financiador. Sem monitoramento, não são exigidas credenciais operacionais;
`health,info`, Swagger e `/actuator/metrics` preservam suas regras anteriores.

Consulte [ativação, geração privada de credenciais e testes](docs/observabilidade.md#exposição-prometheus-local--entrega-441).
Compose e scrape são acrescentados separadamente na 4.4.2, descrita abaixo.
A 4.4.1 não acrescentou Grafana, buckets ou SLOs.

Última validação local da 4.4.1: `clean build --console=plain` aprovado em
**2min43s**, com **322 testes** (124 do Banco DUP e 198 da Signatária), incluindo
os **10 testes verticais**, com zero falhas, erros ou ignorados. Foram adicionados
**45 testes** desde o baseline de 277.

O bypass por remapeamento do Actuator foi reproduzido e sua correção validada com
HTTP real nas duas aplicações. Configurações incompatíveis de rotas e de servidor
de gerenciamento são rejeitadas na inicialização do monitoramento.
O incremento foi aprovado na branch `feat/4.4-monitoramento` e posteriormente
integrado à `main` pelo PR #3.

## Coleta Prometheus — Entrega 4.4.2

**Aprovada tecnicamente em Code Review e integrada à `main` pelo PR #3.** O Compose
complementar [docker-compose.monitoramento.yml](infra/local/docker-compose.monitoramento.yml)
executa somente `prom/prometheus:v3.13.5`, publica `127.0.0.1:9090` e mantém as
séries em volume próprio. O Compose PostgreSQL permanece independente e inalterado.

A prova inicial com container Linux descartável alcançou ambas as aplicações por
`host.docker.internal:8080/8081`, recebendo HTTP 401 com desafio Basic, sem enviar
credenciais. As aplicações permaneceram em `127.0.0.1`, com a segurança da 4.4.1.
Essa conectividade foi comprovada no Docker Desktop local; deve ser revalidada em
outro ambiente, sem ampliar o bind nem abrir firewall.

Os jobs `banco-dup` e `signataria` coletam `/actuator/prometheus` a cada 15s, com
timeout de 5s e credenciais independentes em arquivos privados ignorados pelo Git.
Ambos ficaram `UP`; foram coletadas métricas JVM, HTTP, JDBC e operações reais,
incluindo uma Escrituração concluída pelo worker e aumento de contador após consulta.

Siga o [guia de infraestrutura](infra/local/README.md#coleta-prometheus--entrega-442)
para provisionar os arquivos privados, validar e iniciar o Compose. Veja
[evidências, consultas e limites](docs/observabilidade.md#coleta-prometheus--entrega-442).
O build continua independente do Prometheus; Grafana, dashboards e SLOs não fazem
parte deste incremento.

Validação da 4.4.2: `clean build --console=plain` aprovado em **3min**, com o
Prometheus parado: **322/322 testes** (124 do Banco DUP e 198 da Signatária),
incluindo os **10 verticais**, sem falhas, erros ou ignorados.

## Grafana e confiabilidade — Entrega 4.4.3

**Aprovada tecnicamente após inspeção visual manual pelo responsável e integrada
à `main` pelo PR #3.** O Compose de
monitoramento acrescenta Grafana OSS **13.3.1** em `127.0.0.1:3000`, com volume
próprio e senha administrativa aleatória em secret local ignorado pelo Git.
Acesso anônimo e cadastro público estão desabilitados; senha ausente, caminho
como diretório ou arquivo vazio/em branco impedem a inicialização.

A entrega 4.4.3 provisionou dois dashboards na pasta **Duplicata local**:
**Saúde e integração** e **Operações de Duplicatas**. O datasource de UID
`duplicata-prometheus` consulta `http://prometheus:9090` pela rede Docker.
Histogramas seletivos dos dois timers de operação permitem p95 de consultas
bem-sucedidas, somente com pelo menos 20 amostras em 15min. Nenhum timer é duplicado.

As referências experimentais são 99% de sucesso técnico por camada e p95 de
consulta até 2s. Credencial de integração recusada conta como falha técnica;
rejeições classificadas ficam separadas. Sem tráfego não aparece sucesso de 100%.
`up` mede coleta; transições contam eventos após commit, sem representar estoque.
Não há alertas ou promessa de disponibilidade de produção.

Veja [provisionamento privado, acesso e operação](infra/local/README.md#grafana--entrega-443)
e [definições, PromQL e evidências](docs/observabilidade.md#grafana-e-confiabilidade--entrega-443).

Validação da 4.4.3: build completo aprovado em **4min25s**, com Prometheus e
Grafana parados. **324/324 testes** (125 do Banco DUP e 199 da Signatária),
incluindo os **10 verticais**, zero falhas, erros ou ignorados. Seis casos PromQL
adicionais passaram no `promtool`; os dois dashboards foram verificados pela API
com dados reais. O responsável confirmou pessoalmente o funcionamento dos dois
dashboards. Essa validação visual é manual; o Computer Use não realizou a inspeção.
A revisão consolidada local aprovou os três incrementos da 4.4. Os seis testes
PromQL passaram novamente e foram integrados ao job obrigatório `Build e testes`,
sem alterar seu nome ou identidade. O histórico de 324 testes Gradle foi preservado;
o build não foi repetido nesta mudança restrita ao workflow e à documentação.
Posteriormente, o PR #3 integrou a entrega em `42be1338`; o CI pós-merge aprovou
324 testes Gradle e seis testes PromQL, conforme o registro do estado atual.

## Observabilidade de IA

Os três incrementos do ADR 0019 estão integrados à `main`, com a CI pós-merge aprovada. [PR #66](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/66) · [ADR 0019](docs/adr/0019-observabilidade-de-ia.md#integração-e-publicação)

O dashboard **Banco DUP — Observabilidade de IA** acompanha inferência, custo estimado e limites de orçamento, a decisão humana antes de uma chamada MCP e a recuperação de evidências do RAG. Os painéis leem uma captura por processo, com latências medidas e uso reportado pelos simuladores.

![Grafana com dados simulados. O agente registra oito tentativas, 40 tokens de saída, custo estimado de US$ 0,001556 e dois bloqueios de orçamento.](docs/evidencias/observabilidade/ia-inferencia.png)

[Decisões e chamadas MCP](docs/evidencias/observabilidade/ia-financeiro.png) · [Recuperação e síntese RAG](docs/evidencias/observabilidade/ia-rag.png) · [Evidências e reprodução](docs/evidencias/observabilidade/README.md)

## Segurança e guardrails de IA

O [PR #68](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/68) integrou os quatro incrementos do ADR 0020 à `main`. A CLI valida propostas e respostas MCP, exige consentimento antes do envio externo e descarta sínteses regulatórias incompatíveis. O painel consolida motivos fixos de bloqueio sem expor conteúdo das interações.

![Grafana com 20 bloqueios em 14 séries de fixtures com dados fictícios](docs/evidencias/guardrails/grafana-guardrails.png)

[Controles e limites](docs/adr/0020-seguranca-e-guardrails-de-ia.md) · [Capturas e reprodução](docs/evidencias/guardrails/consolidacao.md)

## Empacotamento Docker — Entrega 4.5.1

Três Dockerfiles multi-stage constroem os executáveis com o Gradle Wrapper e
Java 21, com bases Temurin fixadas por digest. As imagens finais usam JRE 21 e
UID/GID `10001:10001`, sem ferramentas de build ou perfis ativados implicitamente.
O contexto restrito por `.dockerignore` exclui arquivos privados e saídas locais.

Execute os builds na raiz:

```powershell
docker build -f duplicata-escritural-financiamento-api/Dockerfile -t duplicata-escritural-financiamento-api:4.5.1-local .
docker build -f duplicata-escritural-signataria-api/Dockerfile -t duplicata-escritural-signataria-api:4.5.1-local .
docker build -f duplicata-escritural-signataria-worker/Dockerfile -t duplicata-escritural-signataria-worker:local .
```

Veja [decisões, configuração externa, execução em loopback e validação](docs/continuous-delivery.md).
O guia também registra a restrição de HTTP em loopback na integração, a dependência
PostgreSQL, o fluxo de publicação da 4.5.2 e o planejamento da 4.5.3.

O [ADR 0011](docs/adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)
define o empacotamento no GHCR a partir dos bootJARs verificados da
tentativa aprovada da CI de push. Essa etapa reutiliza os Dockerfiles
locais e confere o SHA-256 do JAR dentro da imagem antes do scan.

A **4.5.1 foi aprovada tecnicamente em Code Review**, sem achados bloqueantes.
Foram aprovados 324 testes Gradle e seis PromQL; health, segurança básica e
graceful shutdown foram verificados. Os JARs recompilados tiveram SHA-256
idêntico aos das imagens daquela validação local. As ressalvas
sobre CVEs, ARM64, autenticação local e ausência de teste completo do fluxo
financeiro pelos containers permanecem no guia de CD. O registro da aprovação
e o único commit local resultaram em `49c4c51`. O workflow separado da 4.5.2
publica somente após CI de push aprovado para SHA pertencente à `main`, com
tag por SHA completo, digest registrado e bloqueio de vulnerabilidades críticas.
A revisão técnica local da 4.5.2 ocorreu antes da integração à `main`. Detalhes de
permissões, reexecução, scan e limitações estão no guia de CD. O primeiro scan
detectou quatro CRITICAL em Tomcat 11.0.24 por imagem, além de HIGH em Jackson.
A remediação coordenada com **Spring Boot 4.1.2** confirmou Tomcat 11.0.27 e
Jackson 3.1.7/2.21.7 nos artefatos, mantendo 324 testes Gradle e seis PromQL
aprovados. Os novos scans têm **zero CRITICAL/HIGH**, e a guarda passou nas duas
imagens. Permanecem 47 MEDIUM/13 LOW por imagem, incluindo OpenTelemetry
CVE-2026-118259; isso não equivale a ausência de vulnerabilidades ou aceite de
produção. O aceite técnico inclui 324 testes Gradle, seis PromQL, 23 testes
Python (também aprovados em execução independente pelo responsável), dois builds
Docker e smoke tests aprovados. A validação daquela revisão foi local. A avaliação
de OpenTelemetry para eventual implantação permanece pendente. O histórico e os
riscos estão no guia de CD.

## Integração contínua e contribuições

O workflow [CI](.github/workflows/ci.yml) executa em PRs direcionados à
`main`, pushes em `main` e execução manual. O job **Build e testes** usa Ubuntu
24.04, Temurin 21 e o Gradle Wrapper, executando a suíte completa com Docker e
Testcontainers, sem excluir os testes verticais ou exigir coletor externo.
Relatórios XML/HTML são preservados como artefatos mesmo após falha do build,
quando disponíveis, e os totais JUnit são apresentados no resumo da execução.

O GitHub Flow foi adotado conforme o [guia de contribuição](CONTRIBUTING.md):
feature branches por entrega, PR para `main`, CI, Code Review e aceite técnico
antes do merge. O [ruleset `27240150`](https://github.com/Lildtz/duplicata-escritural-financiamento/rules/27240150)
está ativo na `main`, exigindo PR, check **Build e testes** do GitHub Actions e
branch atualizada, com zero aprovações obrigatórias, sem bypass e com force push
e exclusão bloqueados.

O [PR #1](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/1)
foi integrado por squash em `482b7f5`. O [CI pós-merge na `main`](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/43530852930)
aprovou 277 testes (101 do Financiamento e 176 da Signatária), incluindo os dez
verticais, sem falhas, erros ou ignorados. Os [relatórios JUnit e HTML](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/43530852930/artifacts/14087297417)
foram publicados na execução, com retenção de sete dias.

Esse foi o primeiro marco validado de CI. O PR #3 integrou posteriormente a 4.4,
com 324 testes Gradle e seis casos PromQL aprovados. Os marcos seguintes estão no
[roadmap](docs/roadmap.md#estado-atual).

## Evolução do projeto
O desenvolvimento segue entregas incrementais, priorizando funcionalidades verificáveis, testes automatizados e decisões arquiteturais justificadas.

Cada entrega relevante deve manter atualizados o estado dos componentes, as instruções de execução e a documentação técnica.

Consulte o [Roadmap do Projeto](docs/roadmap.md) para acompanhar
as fases planejadas, os entregáveis e o progresso da implementação.

## Referências e limitações

O domínio será fundamentado, sempre que possível, em documentação pública e oficial, incluindo legislação brasileira e materiais do Banco Central, da B3 e da Núclea.

**Este é um projeto independente, educacional e experimental.** Não possui integração real ou vínculo institucional com essas entidades. Interfaces externas serão representadas por mocks e simuladores desenvolvidos com base em informações públicas.
