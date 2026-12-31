# Roadmap — Plataforma de Duplicata Escritural

Este documento acompanha as entregas incrementais da plataforma experimental de Duplicata Escritural, sob a perspectiva do Banco DUP, um Agente Financiador simulado.

O progresso é registrado com base nas implementações conhecidas. Uma funcionalidade implementada ainda pode depender de Code Review, execução dos testes e homologação técnica para ser considerada concluída.

**Última atualização de referência:** 17/12/2026.

## Estado atual

**Agenda Online (5.4.5) integrada à `main`.** O [PR #14](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/14) integrou quatro rotas locais e a migration V9 em `68b937e`. O IUD simulado da V8 permanece integrado. O marco da Agenda registra 1.054 testes Java, seis casos PromQL e publicação das duas imagens no GHCR. [Detalhes e evidências da 5.4.5](#agenda-online-integrada--545)

**Entrega 4.4 — integrada à `main` pelo [PR #3](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/3), merge `42be1338dce4cf305318779ce7ccf54b5bbd1796`, com [CI pós-merge aprovado](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/44280078489): 324 testes Gradle e seis testes PromQL.** A 4.3 permanece integrada em `482b7f5`, com proteção da `main` ativa; a 4.2 em `54357e8`, a 4.1 em `03290c8` e a 3.4 em `27e950e`.

Os três incrementos da 4.4 foram aprovados em revisão consolidada, com inspeção
visual manual dos dashboards pelo responsável. O histórico da branch
`feat/4.4-monitoramento` e das validações locais está preservado abaixo.
O [PR #4](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/4) integrou
a 4.5.1 e a 4.5.2 à `main` em `01783f8`. A publicação das duas imagens no
GHCR foi validada. A **4.5.3 — Deployment remoto** foi deliberadamente
postergada para o final do projeto, sem implantação ou contratação de infraestrutura.

A [Entrega 5.1 — Elegibilidade de duplicatas](elegibilidade-duplicatas.md) foi
integrada à `main` pelo [PR #5](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/5)
em `3fe10c9`. A Entrega 5.1.5 foi integrada pelo
[PR #6](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/6) em `5e46882`.
A [Entrega 5.2 — Concentração nominal por sacado](concentracao-nominal-por-sacado.md)
foi integrada à `main` pelo [PR #7](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/7)
em `f0135ca`. O [Histórico de Liquidações](historico-liquidacoes.md) foi
integrado à `main` pelo PR #8 em `e0f3704`, com CI pós-merge aprovado
e publicação das duas imagens no GHCR concluída.

| Entrega | Descrição                                 | Situação                          |
| ------- | ----------------------------------------- | --------------------------------- |
| 0       | Fundação técnica e decisões arquiteturais | Concluída                         |
| 1       | Recebimento de Escrituração Manual        | Implementada                      |
| 2       | Processamento assíncrono de Escrituração  | Implementada                      |
| 3.1     | Identidades e autorização de consulta     | Implementada                      |
| 3.2     | Consulta local protegida de recebíveis    | Aprovação técnica retrospectiva em 13/11/2026 |
| 3.3     | Integração HTTP do Banco DUP              | Aprovação técnica final em 13/11/2026; versionada em `04081ca` |
| 3.4     | Validação vertical do fluxo               | Aprovação técnica final em 13/11/2026; versionada em `27e950e` |
| 4.1     | OpenAPI e Swagger UI                      | Aprovada tecnicamente em 13/11/2026; versionada em `03290c8` |
| 4.2     | Observabilidade                          | Aprovação técnica final em 13/11/2026; versionada em `54357e8` |
| 4.3     | CI com GitHub Actions                     | Aprovada técnica e operacionalmente em 13/11/2026; integrada em `482b7f5` |
| 4.4     | Monitoramento                            | Integrada pelo PR #3 em `42be1338`; CI pós-merge: 324 testes Gradle e seis PromQL aprovados |
| 4.5     | Continuous Delivery                      | 4.5.1 e 4.5.2 integradas pelo PR #4 em `01783f8`. Publicação no GHCR validada com os bootJARs da CI no aceite operacional do ADR 0011. 4.5.3 postergada para o final do projeto |
| 5.1     | Motor de Elegibilidade de Duplicatas      | Integrada à `main` pelo PR #5 em `3fe10c9`. CI pós-merge aprovado |
| 5.1.5   | Otimização do AGENTS.md                   | Integrada à `main` pelo PR #6 em `5e46882`. CI pós-merge aprovado |
| 5.2     | Concentração nominal por sacado           | Integrada à `main` pelo PR #7 em `f0135ca`. CI pós-merge aprovado |
| 5.3     | Exposição de crédito contratada por sacado | Integrada à `main` pelo PR #10 em `b077360`. CI pós-merge e publicação no GHCR aprovados |
| 5.4.1   | Domínio de disponibilidade de duplicatas  | Concluída e integrada pelo PR #12 em `2ad3936`. Avaliação interna |
| 5.4.2   | Diretrizes de aderência contratual à B3   | Concluída e integrada pelo PR #12 em `2ad3936` |
| 5.4.3   | Opt-in e Opt-out RDE                     | Concluída e integrada pelo PR #12 em `2ad3936`. Sete endpoints locais |
| 5.4.4   | Identificador Único da Duplicata          | Concluída e integrada pelo PR #12 em `2ad3936`. IUD simulado e V8 |
| 5.4.5   | Agenda Online                            | Integrada pelo PR #14 em `68b937e`. Fotografia durável, quatro rotas locais e V9 |
| 5.4.6.1 | Especificação das consultas financeiras  | Concluída e aprovada arquiteturalmente |
| 5.4.6.2 | Projeção estrutural de Carteira e Unidades | Integrada pelo PR #18 em `67f41b0`. Projeção nominal por Carteira e Unidade representada |
| 5.4.6.3 | Evidências financeiras da Agenda | Integrada pelo PR #18 em `67f41b0`. V10 e consulta interna por Carteira e Unidade representada |
| 5.4.6.4 | Consultas HTTP locais da Carteira | Integrada pelo PR #18 em `67f41b0`. Subconjunto HTTP local dos §§ 8.2.4–8.2.5, com ADR 0009 |
| 5.4.7   | Adapter RDE do Banco DUP | Integrada pelo PR #20 em `699467b`. CI pós-merge e publicação no GHCR confirmados pelo mantenedor |
| 5.4.8   | Integração vertical RDE | Integrada pelo PR #22 em `913a4ce`. CI pós-merge e publicação no GHCR confirmados pelo mantenedor |
| Após 5.4 | Triagem nominal por IUD na Agenda Online | Integrada pelo PR #44 em `eadf6cc`. CI pós-merge aprovada e publicação no GHCR concluída |
| Após 5.4 | Seleção nominal RDE por IUD na Agenda Online | Integrada pelo PR #46 em `5a71fb7`. Consulta em lote, seleção e concentração nominal validadas localmente |
| Após 5.4 | Simulação de desconto de duplicatas escriturais | Integrada pelo PR #48 em `1764c85`. CI pós-merge aprovada e publicação no GHCR concluída. [Evidências](#simulação-de-desconto-de-duplicatas-escriturais) |
| Manutenção | Spring Boot 4.1.4 | Integrada pelo [PR #50](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/50) em `1e7d923`. CI pós-merge aprovada e três imagens publicadas no GHCR. [Digests, proveniência e comparação Trivy](continuous-delivery.md#atualização-do-spring-boot-para-414) |
| Manutenção | Security — guarda de inventário Java | Integrada pelo PR #51 em `6b0f2ef`. CI pós-merge aprovada e publicação no GHCR bloqueada por inventário incompleto. [Evidências](continuous-delivery.md#encerramento-de-security-e-publicação-do-mcp-server) |
| Após 5.4 | MCP Server | Integrado pelo PR #52 em `e54f570`. CI pós-merge aprovada e publicação no GHCR bloqueada. [Entrega](#mcp-server) |
| Após 5.4 | Agente de Financiamento | Integrado pelo PR #54, com CI pós-merge aprovada. Aceite operacional com LLM real pendente por limitação de RAM. [Entrega e publicação](#agente-de-financiamento) |
| Após 5.4 | Múltiplos provedores de LLM | Integrado pelo PR #56, com CI pós-merge aprovada. Aceite parcial do ensaio OpenAI. Aceite operacional completo pendente. [Ollama e OpenAI selecionáveis por configuração](#múltiplos-provedores-de-llm) |
| Manutenção | Recuperação da publicação no GHCR | Correção da F01 integrada no PR #58. Aceite operacional concluído com as três imagens publicadas. [Publicação e evidências](#recuperação-da-publicação-no-ghcr) |
| Após 5.4 | Planejamento inteligente de financiamento | Integrado pelo PR #70 em `f32fa71`. CI pós-merge aprovada e três imagens publicadas no GHCR. Ensaios com modelos reais pendentes. [Entrega e evidências](#planejamento-inteligente-de-financiamento) |
| Após 5.4 | Orquestração inteligente de ferramentas do Agente de Financiamento | Integrada pelo PR #72, com CI pós-merge aprovada e publicação no GHCR concluída. Terra v4 com 36/36 critérios no piloto assistido. Luna v4 com cobertura parcial de 16/36 observações e 13 critérios atendidos. Ensaio com Ollama real pendente. [Entrega e evidências](#orquestração-inteligente-de-ferramentas) |

---

## Entrega 0 — Fundação técnica

Estruturação inicial do projeto e definição dos princípios arquiteturais.

- [x] Definir os objetivos e os limites da plataforma.
- [x] Organizar o monorepo.
- [x] Definir a nomenclatura dos componentes.
- [x] Estabelecer as fronteiras arquiteturais.
- [x] Registrar decisões arquiteturais em ADRs.
- [x] Definir a estratégia inicial de testes.
- [x] Criar a documentação de entrada do projeto.

**Decisão relevante:** conforme o ADR 0003, a aplicação `duplicata-escritural-signataria-api` reúne as capacidades de Escrituração e Registro, preservando a separação lógica entre suas responsabilidades.

## Entrega 1 — Recebimento de Escrituração Manual

**Aplicação:** `duplicata-escritural-signataria-api`

Implementação do recebimento durável de solicitações de Escrituração Manual.

Capacidades implementadas:

- Recebimento de solicitações por API REST.
- Consulta do processamento por identificador.
- Persistência em PostgreSQL.
- Controle transacional de idempotência.
- Autenticação local do Sacador.
- Migrations com Flyway.
- Validações e tratamento de erros.

**Limitação:** nesta entrega, receber uma solicitação não representa a criação efetiva de uma Duplicata.

## Entrega 2 — Processamento assíncrono de Escrituração

**Aplicação:** `duplicata-escritural-signataria-api`

Evolução do recebimento durável para processamento assíncrono interno.

Capacidades implementadas:

- Processamento assíncrono com estado persistido.
- Controle de tentativas e reprocessamento.
- Recuperação de processamentos pendentes.
- Criação de Duplicatas locais simuladas.
- Controle de concorrência e integridade transacional.
- Persistência dos resultados.
- Habilitação explícita do agendador.

Na Entrega 2, a criação local ainda não atribuía IUD. A V8 acrescentou a identidade escritural simulada na 5.4.4. A Escrituração local mantém escopo simulado e a criação da Duplicata, por si só, não comprova disponibilidade financeira.

## Entrega 3 — Consulta autorizada de recebíveis

**Objetivo:** permitir que o Banco DUP solicite autorização ao Sacador e consulte recebíveis disponíveis no simulador da Signatária para análise preliminar.

Esta entrega estabelece a primeira integração funcional entre duas aplicações independentes.

### 3.1 — Identidades e autorização

**Situação: implementada.**

- [x] Diferenciar as identidades do Sacador e do Financiador.
- [x] Implementar solicitação de autorização.
- [x] Implementar decisão do Sacador.
- [x] Implementar consulta e revogação.
- [x] Persistir o estado da autorização.
- [x] Restringir operações conforme o participante autenticado.

### 3.2 — Consulta local protegida

**Situação: implementada; aprovação técnica retrospectiva registrada em 13/11/2026, sem defeitos funcionais bloqueantes.**

- [x] Disponibilizar consulta paginada de Duplicatas locais.
- [x] Restringir a consulta ao Financiador autorizado.
- [x] Validar estado e vigência da autorização.
- [x] Preservar isolamento por Sacador e CNPJ completo.
- [x] Retornar projeção mínima dos títulos.
- [x] Manter a propriedade da entidade Duplicata na Escrituração.
- [x] Revalidar a autorização em cada consulta.
- [x] Confirmar build e testes relevantes.
- [x] Realizar revisão retrospectiva da implementação associada a `eba5d38`.
- [x] Registrar aceite técnico retrospectivo da 3.2 em 13/11/2026.

A consulta não representa uma Agenda regulatória completa nem comprova disponibilidade para financiamento.

Na preparação da 3.3, o build completo confirmou novamente os 163 testes anteriores,
incluindo PostgreSQL/Testcontainers. A revisão corretiva verificou o histórico Git
disponível: `eba5d38` registra a implementação da 3.2; `556528a` introduziu o roadmap
com aprovação marcada e, simultaneamente, revisão a confirmar. Não foi encontrado
registro inequívoco de aprovação em commits, tags, notas Git ou documentos locais.
O checklist foi corrigido para separar testes aprovados de aprovação formal pendente.
A revisão retrospectiva foi realizada nesta sessão em 13/11/2026 e examinou segurança,
autorização por Financiador, paginação, isolamento, falhas, transações, contratos,
testes e ADRs. Não encontrou defeitos funcionais bloqueantes na 3.2 e emitiu parecer
favorável à aprovação atual. Isso não comprova aprovação histórica anterior.
O aceite técnico retrospectivo foi autorizado e registrado em 13/11/2026,
sem retroagir sua data. Nenhuma aprovação histórica foi presumida, o commit
`eba5d38` foi preservado e nenhum comportamento funcional da 3.2 foi alterado.

### 3.3 — Integração HTTP Banco DUP–Signatária

**Situação: implementada e validada; aprovação técnica final registrada em 13/11/2026, após Code Review e revisão corretiva favoráveis.**

**Aplicações envolvidas:**

- `duplicata-escritural-financiamento-api`
- `duplicata-escritural-signataria-api`

Escopo:

- [x] Implementar a integração HTTP síncrona.
- [x] Introduzir o `GatewayRegistradora` como porta de integração.
- [x] Implementar o adapter HTTP usando Spring `RestClient`.
- [x] Configurar autenticação técnica entre as aplicações.
- [x] Permitir solicitação de autorização a partir do Banco DUP.
- [x] Consultar o estado da autorização.
- [x] Consultar os recebíveis locais autorizados.
- [x] Configurar timeouts.
- [x] Tratar falhas de integração e traduzir erros.
- [x] Preservar a separação entre os modelos das aplicações.
- [x] Implementar testes automatizados da integração.
- [x] Atualizar README e guia técnico com contratos, configuração e limitações.
- [x] Avaliar favoravelmente a implementação e a revisão corretiva da 3.3.
- [x] Registrar aprovação técnica final em 13/11/2026.
- [x] Autorizar o commit único de encerramento da 3.3, sem push.

**Evidências técnicas:** casos de uso em `financiamento.consultarecebiveis.aplicacao`,
porta e modelos próprios em `dominio`, adapter/configuração em
`infraestrutura.integracao.signataria`. São consumidos os três contratos existentes
(solicitação de autorização, consulta de autorização e página de Duplicatas).
A credencial Bearer identifica exclusivamente o Financiador provisionado na Signatária;
não é repassada identidade de participante por parâmetro ou header arbitrário.

Testes do Financiamento usam Mockito, MockRestServiceServer e HTTP descartável do JDK,
sem novas dependências. Cobrem sucesso, paginação, vazio, negação após revogação/expiração,
404 genérico, token rejeitado, falhas HTTP/transporte, resposta incompatível, bootstrap,
configuração, timeout real e recusa de redirecionamento. As regressões da Signatária
permanecem em PostgreSQL/Testcontainers. Comando de validação: `.\gradlew.bat clean build`.
Resultados consolidados e procedimentos estão no [guia técnico](autorizacao-consulta.md#entrega-33--integração-http-do-banco-dup).

A revisão corretiva preservou o código funcional: o POST remoto retorna 201 tanto
na criação quanto na repetição idempotente válida; conflito mantém 409. Testes do
adapter e da Signatária reforçam esses casos e a ausência de retry da aplicação.
HTTP 429 não é previsto pelo contrato atual e permanece `RESPOSTA_INCOMPATIVEL`.
A identidade continua definida pelo Bearer provisionado, com a conferência operacional
do vínculo token/Financiador explicitada no guia. A avaliação favorável da implementação
e o aceite técnico da revisão corretiva da 3.3 foram informados nesta sessão.
A aprovação técnica final da 3.3 foi autorizada e registrada em 13/11/2026.
O commit de encerramento foi autorizado separadamente; seu registro e identificador
são verificáveis no histórico Git. A aprovação técnica não substitui esse registro.
A aprovação retrospectiva da 3.2 está registrada separadamente, sem inventar aceite anterior.

**Restrições:**

O Banco DUP não acessa diretamente o banco de dados da Signatária e não assume a propriedade dos títulos.

Esta entrega não contempla concessão de crédito, Kafka, MCP, Spring AI, retry automático ou circuit breaker.
Não foram criados endpoints de entrada no Banco DUP: os casos de uso são beans Spring
disponíveis no perfil `local`. A referência `consultadaEm` é local, pois o contrato
da 3.2 não publica instante de consulta. Não há snapshot entre páginas.
O fluxo real entre as duas aplicações não foi executado nesta entrega; permanece na 3.4.

**Critério de conclusão:** o Banco DUP utiliza as capacidades autorizadas da Signatária por HTTP, com autenticação, contratos e tratamento de falhas verificados.

### 3.4 — Validação vertical

**Situação: validação vertical aprovada tecnicamente em 13/11/2026 e versionada em `27e950e`, após autorização explícita.**

- [x] Executar ambas as aplicações integradas.
- [x] Validar solicitação de autorização pelo Banco DUP.
- [x] Validar aprovação pelo Sacador.
- [x] Consultar recebíveis autorizados pelo Banco DUP.
- [x] Validar recusa, revogação e expiração.
- [x] Testar isolamento entre participantes.
- [x] Executar regressões das entregas anteriores.
- [x] Documentar a execução automatizada completa em ambiente descartável.
- [x] Registrar aprovação técnica final do Code Review da 3.4 em 13/11/2026.

**Evidências:** `FluxoConsultaAutorizadaVerticalTests` executa nove casos com
PostgreSQL `postgres:18-alpine`/Testcontainers e V1–V3 aplicadas pela Signatária real.
O teste do Banco DUP depende apenas do JAR executável da Signatária, iniciado em
processo separado, com HTTP em porta dinâmica, perfil `local`, Bearers provisionados
e agendador real. O contexto Spring do Banco DUP obtém `ServicoConsultaRecebiveis`
e utiliza a configuração existente de `GatewayRegistradoraHttp`/`RestClient`.

São criadas três Duplicatas por Escrituração Manual para o Sacador principal,
mais uma de outro Sacador para verificar isolamento. Também há um Sacador sem
títulos e dois Financiadores. Foram verificados PENDENTE/ATIVA, recusa, revogação
entre páginas, expiração real, 404 genérico, Bearer inválido, decisão por Sacador
alheio, paginação, precisão decimal, repetição 201/Location e conflito 409.
Não houve defeito funcional confirmado nem alteração de produção ou migrations.
Comando e detalhes estão no [guia da 3.4](autorizacao-consulta.md#entrega-34--validação-vertical).

O primeiro ensaio passou em 8/9 casos; a asserção que comparava integralmente
dois Problems 404 foi corrigida para respeitar `instance`, que contém o caminho
público solicitado. A execução específica seguinte passou em 9/9 casos.
Em 13/11/2026, `.\gradlew.bat clean build` passou em 1min43s: 263 testes,
sendo 100 do Financiamento (incluindo os nove verticais) e 163 da Signatária,
sem falhas, erros ou ignorados. `git diff --check` também passou.

Após os ajustes finais, o JAR da Signatária passou a ser input rastreável da tarefa
de teste e a expiração manteve relógio real, com margem de 30s/45s. A prova
incremental confirmou `UP-TO-DATE` sem mudanças e reexecução ao alterar somente
o conteúdo do JAR. O build completo seguinte passou em 2min38s, novamente com
263 testes aprovados, incluindo os nove verticais, sem falhas, erros ou ignorados.
A aprovação técnica final foi registrada em 13/11/2026. Após autorização explícita,
o commit `27e950e` versionou exclusivamente os sete arquivos da 3.4, sem alterações da 4.1 e sem push.

**Limites:** o Banco DUP é iniciado sem servidor HTTP, pois os casos de uso não
possuem endpoints de entrada. A comunicação de saída é HTTP real. O teste exige
Docker e Java 21; não acessa o banco persistente do Compose nem infraestruturas
regulatórias. A validação não implica elegibilidade, saldo financiável, Registro,
IUD ou interoperabilidade. Nenhuma próxima entrega foi iniciada.

**Critério de conclusão da Entrega 3:** fluxo demonstrável de ponta a ponta entre Banco DUP e Signatária, com controles de acesso verificados e documentação reproduzível.

---

## Entrega 4.1 — OpenAPI 3 e Swagger UI

**Situação: implementada e validada por HTTP; aprovada tecnicamente em 13/11/2026, com Code Review encerrado favoravelmente. Versionada em `03290c8` após autorização explícita.**

- [x] Separar a 4.1 do commit de encerramento da 3.4.
- [x] Adotar springdoc 3.2.0 somente na Signatária, compatível com Spring Boot 4.1.x.
- [x] Gerar OpenAPI das sete operações HTTP existentes, com DTOs reais e Bearer opaco.
- [x] Expor documentação somente no perfil `local`, mantendo filtros e papéis de negócio.
- [x] Validar JSON, parâmetros, schemas, respostas e recursos da UI por HTTP real.
- [x] Executar regressões HTTP afetadas.
- [x] Executar e registrar o build completo.
- [x] Concluir documentação e revisão do diff.
- [x] Encerrar o Code Review com parecer técnico final favorável em 13/11/2026.
- [x] Registrar aprovação técnica da 4.1 em 13/11/2026.

Swagger usa os caminhos padrão `/swagger-ui.html` e `/v3/api-docs`, sem documentação
de Actuator ou novos endpoints de negócio. Fora de `local`, OpenAPI/UI ficam
desabilitados e as rotas documentais permanecem bloqueadas. Não há alteração em
domínio, persistência ou autenticação. A verificação encontrou uma inconsistência
documental anterior: UUID malformado no GET de processamento retorna 422 pelo
handler existente; o guia foi corrigido sem alterar a regra ou o tratamento de erro.
Procedimentos e evidências estão no [guia técnico](escrituracao-manual.md#openapi-3-e-swagger-ui--entrega-41).
Em 13/11/2026, os testes específicos com regressões HTTP passaram em 61/61 casos.
O build final `.\gradlew.bat clean build` passou em 2min24s: 270 testes (100 do
Financiamento e 170 da Signatária), sem falhas, erros ou ignorados. O JSON gerado,
os quatro grupos e os recursos da UI foram verificados por HTTP, com filtros ativos.
A Signatária também iniciou como JAR em ambiente descartável; a inspeção visual
foi interrompida pelo Computer Use por não conseguir determinar a URL atual do
Chrome no Windows com confiança para aplicar sua política. Não se declara inspeção
visual realizada. Processo e container descartáveis foram encerrados.
Naquela entrega, observabilidade/monitoramento permaneciam futuros.

Na verificação final dos contratos, os testes HTTP confirmaram 401 por Bearer
ausente/inválido e 403 por papel inadequado com `application/problem+json;charset=UTF-8`;
o 403 de autorização própria sem permissão usa `application/problem+json`.
Os media types coincidem com o OpenAPI, sem alteração nos filtros, handlers ou
componentes documentais. As asserções preservam os corpos distintos e o desafio
`WWW-Authenticate: Bearer` somente no 401. Os 61 testes HTTP afetados passaram;
o novo build completo passou em 2min04s, com 270 testes (100 do Financiamento e
170 da Signatária), sem falhas, erros ou ignorados. A aprovação técnica foi registrada
em 13/11/2026, preservando a limitação da inspeção visual não realizada e a evidência
dos testes HTTP de Swagger UI aprovados. Após autorização explícita, o commit
`03290c828f751f838407e314f6fe2e27da137091` encerrou a 4.1 isoladamente no histórico.

## Entrega 4.2 — Observabilidade fundamental

**Situação: implementada e validada; aprovação técnica final em 13/11/2026, com Code Review concluído favoravelmente. Versionada em `54357e8` após autorização explícita.**

- [x] Confirmar a 4.1 encerrada em commit independente e árvore limpa antes de iniciar.
- [x] Adotar o starter OpenTelemetry gerenciado pelo Boot nas duas aplicações.
- [x] Produzir JSON Logstash com serviço e contexto de trace/span, sem credenciais.
- [x] Usar builder RestClient autoconfigurado, preservando Bearer, timeouts e semântica de falhas.
- [x] Verificar W3C e a cadeia de spans entre JVMs por receptor OTLP efêmero de teste.
- [x] Verificar métricas HTTP/JVM, operações com tags finitas e transições após commit.
- [x] Comprovar worker real, rollback sem falsa conclusão e correlação por processamento.
- [x] Expor métricas da Signatária somente em local com autenticação; demais endpoints sensíveis bloqueados.
- [x] Não exigir backend de telemetria para inicialização ou testes.
- [x] Concluir build completo e revisão final do diff.
- [x] Aprovar os ajustes de robustez dos testes JDBC e Awaitility.
- [x] Aprovar três execuções independentes do teste OTLP.
- [x] Encerrar Code Review e registrar aprovação técnica final em 13/11/2026.
- [x] Versionar após autorização, no commit `54357e8d53aa6796f70ac6faa587523cb73c7382`.

A validação específica passou com 29 testes do Banco DUP e 44 da Signatária,
sem falhas, erros ou ignorados. O novo caso vertical verifica `traceparent`, bit
sampled, trace compartilhado, spans distintos e relações pai/filho, incluindo
spans intermediários nativos do Spring Security. Os logs JSON são verificados
com IDs de contexto, serviço e ausência dos tokens/hashes efêmeros. O teste real
do worker não conta uma conclusão revertida e observa a nova tentativa confirmada.

Os ensaios iniciais identificaram a necessidade do starter RestClient do Boot 4,
do appender estruturado no Logback existente e de desabilitar exportação OTLP de
métricas por padrão. Duas asserções de tracing foram ajustadas aos flags W3C
válidos e aos spans intermediários efetivamente produzidos. Não foi necessário
alterar regra de negócio, segurança de negócio, transação, migration ou ADR.
Procedimentos, métricas, sampling/exportação e limites: [guia de observabilidade](observabilidade.md).

A regressão HTTP e a suíte completa do Banco DUP passaram em 1min43s. Na validação
inicial, `.\gradlew.bat clean build --console=plain` passou em 2min24s, com 277 testes:
101 do Financiamento (dez verticais: nove anteriores e um de observabilidade) e
176 da Signatária. Zero falhas, erros e ignorados. O build não exigiu coletor externo;
os relatórios não contêm avisos de falha de exportação OTLP. `git diff --check`
passou. O diff contém somente instrumentação, configuração, testes e documentação.

A revisão final removeu a exigência de exatamente três eventos JDBC, preservando
JSON válido, metadados, códigos/SQLState permitidos e substituição segura de mensagens.
Também corrigiu a intermitência de chegada dos spans: as buscas por raiz e servidor
agora verificam `Optional` por asserção antes do acesso, permitindo novas tentativas
pelo Awaitility dentro dos mesmos 15s, sem `Thread.sleep` ou alteração do receptor.
As três execuções independentes do teste OTLP, com `--rerun-tasks` e sem mudanças
entre elas, passaram em 1min, 43s e 41s. A suíte vertical completa passou com dez
testes em 1min03s. O último `clean build --console=plain` passou em 2min21s: 277
testes (101 do Financiamento e 176 da Signatária), zero falhas, erros e ignorados.
Essas correções e evidências foram aprovadas tecnicamente em 13/11/2026; o Code
Review está encerrado favoravelmente. O versionamento foi autorizado e registrado
em `54357e8`, preservando o pacote de 35 arquivos. Nenhum backend externo de
monitoramento foi validado.

O processamento não persiste contexto de trace: a correlação com o recebimento
usa o ID técnico. Não há novos spans SQL/JDBC, retry da integração, coletor
obrigatório, dashboards ou monitoramento centralizado. AGENTS e ADRs preservados.

## Entrega 4.3 — CI com GitHub Actions e GitHub Flow

**Situação: aprovada técnica e operacionalmente em 13/11/2026. Code Review encerrado, PR #1 integrado e CI pós-merge aprovado. GitHub Flow adotado.**

- [x] Confirmar a feature branch `feat/4.3-github-actions`, base `54357e8` e árvore inicialmente limpa.
- [x] Criar um workflow com PRs para `main`, pushes em `main` e execução manual.
- [x] Configurar um único job estável `Build e testes`, Ubuntu 24.04 e Temurin 21.
- [x] Utilizar Wrapper com bit executável Git e validação pelo `setup-gradle`.
- [x] Preservar build completo, Testcontainers e os dez testes verticais, incluindo OTLP.
- [x] Usar somente cache básico do `setup-gradle`, sem cache Gradle duplicado.
- [x] Preservar XML/HTML e gerar resumo numérico JUnit mesmo após falha.
- [x] Restringir permissões a `contents: read`, sem credenciais persistidas, deploy ou publicação de releases.
- [x] Documentar GitHub Flow em `CONTRIBUTING.md`, sem branches permanentes adicionais.
- [x] Concluir validações locais, build completo e revisão do diff.
- [x] Obter Code Review e aceite técnico.
- [x] Versionar e publicar a branch após autorização explícita.
- [x] Abrir o primeiro PR e comprovar a execução real no GitHub/Linux.
- [x] Configurar o status check obrigatório nas regras de `main`, após comprovação.
- [x] Integrar o PR #1 por squash e validar o CI disparado na `main`.

O workflow usa actions estáveis fixadas por SHA: checkout 7.0.1, setup-java 6.2.0,
setup-gradle 6.4.1 e upload-artifact 7.0.2. O build é
`./gradlew clean build --no-daemon --console=plain`; não há filtros, exclusões ou
quantidade fixa de testes como critério. PostgreSQL é provisionado por Testcontainers.
Resumo e upload usam `always()`, preservando a falha de qualquer etapa obrigatória.
Os artefatos incluem somente XMLs JUnit e relatórios HTML, com retenção de sete dias.

O cache básico aberto evita o provedor comercial opcional do setup-gradle 6.
Fixar SHAs exige atualização manual das actions e conferência das releases oficiais.

O [PR #1](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/1),
com o commit revisado `358fbd5`, foi integrado por Squash and merge no commit
[`482b7f5`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/482b7f5bb8d64a0a484717a64c5a9940c998ea3c).
A árvore integrada corresponde integralmente ao pacote aprovado de seis arquivos.
O [CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/43526626461)
e o [CI pós-merge da `main`](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/43530852930)
foram aprovados em Ubuntu 24.04, com Java 21, Gradle Wrapper e Docker.

Na execução pós-merge, os XMLs JUnit confirmaram 277/277 testes aprovados:
101 do Financiamento e 176 da Signatária, incluindo dez testes verticais com
PostgreSQL 18/Testcontainers, HTTP real entre JVMs e W3C/OTLP; zero falhas,
erros ou ignorados. O build completo passou em 2min37s. O artefato
[`relatorios-testes`](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/43530852930/artifacts/14087297417)
foi publicado com 22 XMLs JUnit e relatórios HTML dos dois subprojetos.

O [ruleset `27240150`](https://github.com/Lildtz/duplicata-escritural-financiamento/rules/27240150)
está ativo exclusivamente na `main`: exige PR, zero aprovações obrigatórias,
check **Build e testes** originado no GitHub Actions e branch atualizada;
bloqueia force push e exclusão, sem bypass. O README inclui o badge oficial
do workflow para `main`.

Limitação: uma execução pós-merge validada; a estabilidade futura será acompanhada
pelas execuções recorrentes do CI. Naquele encerramento, as entregas 4.4 e 4.5
permaneciam planejadas e não iniciadas.

Validação local em 13/11/2026: YAML analisado com SnakeYAML 2.6 já disponível no cache
Gradle, com asserções de eventos, job, SHAs, permissões, cache, Wrapper e caminhos
de relatórios. Não havia actionlint instalado; isso não equivale à validação do
interpretador de expressões/runner do GitHub. O resumo Python foi exercitado com
ausência de XMLs e com totais de falhas, erros e ignorados. O build local Windows
`.\gradlew.bat clean build --console=plain` passou em 2min58s: 277 testes (101 do
Financiamento e 176 da Signatária), incluindo os dez verticais, sem falhas, erros
ou ignorados. O conteúdo do Wrapper foi preservado; somente seu modo Git mudou
de 100644 para 100755. `git diff --check` passou. Naquela preparação local ainda
não havia commit, push ou PR; o encerramento remoto posterior está registrado acima.

### Paralelismo Gradle do check obrigatório

**Situação:** capacidade encerrada com aceite operacional do
[PR #39](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/39),
integrado à `main` em `360cddd`. O job obrigatório **Build e testes** usa dois
workers Gradle, com execução serial dentro das suítes e PromQL. No pós-merge
com cache quente, o check caiu de 4m49s para 3m31s, redução de 78s (27,0%),
com os mesmos 1.177 casos Java aprovados. A publicação concluiu e as três
imagens foram verificadas no GHCR.

A subida simultânea na fixture vertical ficou como experimento local devido
ao custo de CPU, à complexidade e à falta de ganho comprovado no caminho
crítico. A vigência usada no teste de expiração real e a topologia de job
único foram mantidas. A amostra hospedada valida o ganho observado e carece
de medição direta de pico de CPU e memória.
[CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49853410560/job/153618624052) ·
[Publicação GHCR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49854220893) ·
[Evidências, alternativas e limites](continuous-delivery.md#aceite-operacional-e-encerramento)

## Planejamento restante da Fase 4

Sequência aprovada. A 4.4 foi integrada em `42be1338`, com CI pós-merge aprovado.
A 4.5 foi iniciada em branch independente a partir desse baseline. Os registros
da preparação e das validações locais da 4.4 abaixo descrevem o estado anterior
ao merge; são preservados como histórico, não como pendências atuais.

### 4.4 — Monitoramento

- **4.4.1 — Exposição segura de métricas: aprovada tecnicamente e em Code Review, versionada em `a2dde54` na feature branch, não integrada à `main`.** Registry Prometheus nas
  duas aplicações, perfil opt-in `local,monitoramento`, bind em loopback e Basic
  operacional isolado. Preserva Bearer, Swagger, métricas da 4.2 e CI da 4.3.
  Não exige backend de monitoramento para executar/testar.
- **4.4.2 — Coleta Prometheus: aprovada tecnicamente em Code Review na feature branch, não integrada à `main`.** Compose
  independente com Prometheus 3.13.5, volume persistente, porta 9090 em loopback,
  secrets locais e dois jobs com intervalo de 15s/timeout de 5s. A prova prévia
  Docker Desktop → Windows alcançou ambas as aplicações em loopback por
  `host.docker.internal`, sem alterar a segurança da 4.4.1.
- **4.4.3 — Grafana e confiabilidade: aprovada tecnicamente após inspeção visual manual pelo responsável.**
  Grafana OSS 13.3.1 com senha privada, interface loopback, datasource e dois
  dashboards provisionados. Histogramas seletivos e referências experimentais
  de 99% técnico/p95 de consulta até 2s, com ausência de tráfego e volume mínimo
  tratados explicitamente. Os dois dashboards foram confirmados funcionando pelo
  responsável. A 4.4 está completa funcionalmente na feature branch, não integrada
  à `main`, com revisão consolidada local aprovada e CI remoto ainda não validado.

A feature branch única é `feat/4.4-monitoramento`, base
`bab506f759e7fe6991776876f3178cb9f43ad040`. O PR #2 foi integrado nesse commit;
seu [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/43537039475)
confirmou 277 testes, incluindo dez verticais, sem falhas, erros ou ignorados, em
Ubuntu 24.04, com artefatos JUnit/HTML publicados. Ruleset `27240150` ativo.
Esse é o baseline anterior à 4.4.1, não o total da nova cobertura.
Procedimentos e limites: [observabilidade](observabilidade.md#exposição-prometheus-local--entrega-441).

Validação inicial da 4.4.1 em 17/11/2026: `clean build --console=plain` aprovado
em 3min12s, com 302 testes (114 do Banco DUP e 188 da Signatária), incluindo os
dez verticais, sem falhas, erros ou ignorados. Cobertura acrescida em 25 testes.
Esse resultado registra a primeira implementação, anterior à correção do bypass.

Última validação da 4.4.1: `clean build --console=plain` aprovado em **2min43s**,
com **322 testes** (124 do Banco DUP e 198 da Signatária), incluindo os
**10 testes verticais**, com zero falhas, erros ou ignorados.
São **45 testes adicionados** desde o baseline de 277.

O bypass por remapeamento do Actuator foi reproduzido e sua correção fail-closed
validada com HTTP real nas duas aplicações. Configurações incompatíveis de rotas
e de servidor de gerenciamento são rejeitadas na inicialização do monitoramento.
Os dois Code Reviews foram favoráveis; a 4.4.1 está aprovada tecnicamente e em
Code Review na feature branch `feat/4.4-monitoramento`, ainda não integrada à
`main`. `git diff --check` sem erros. Naquele encerramento da 4.4.1, a 4.4 ainda
estava incompleta.

Validação operacional da 4.4.2 em 17/11/2026: os dois jobs ficaram `UP`, sem erro
de autenticação. Métricas JVM/HTTP de ambas as aplicações, HTTP cliente do Banco
DUP e JDBC da Signatária foram consultadas no Prometheus. Uma Escrituração real
chegou a CONCLUIDO; operações dos beans do Banco DUP usaram o RestClient real e
uma nova consulta elevou o contador coletado de 2 para 3. Dados e credenciais
efêmeros ficaram restritos ao ambiente de prova, sem endpoints novos.

Senha incorreta derrubou somente o respectivo job com HTTP 401, nas duas
aplicações; restauração recuperou `UP`. Aplicação parada produziu conexão recusada;
sem `monitoramento` não houve exportação; reinicialização com o perfil recuperou
a coleta. Listeners 8080/8081/9090 permaneceram em `127.0.0.1`, com sondas TCP aos
IPs Ethernet/Wi-Fi sem conexão e endpoints sensíveis bloqueados. Não houve
alteração de firewall, cadeia de segurança, domínio, migrations ou CI.

Compose e `promtool check config` aprovados, incluindo leitura dos secrets pelo
UID 65534. Procedimentos e limites da prova estão no
[guia de coleta](observabilidade.md#coleta-prometheus--entrega-442). A 4.4.2 está
aprovada tecnicamente em Code Review na feature branch, ainda não integrada à
`main`. Grafana e confiabilidade são acrescentados separadamente pela 4.4.3.

Build completo da 4.4.2: `.\gradlew.bat clean build --console=plain` aprovado em
**3min**, com o Prometheus parado. XMLs confirmaram **322/322 testes**: 124 do
Banco DUP e 198 da Signatária, incluindo os **10 verticais**, com zero falhas,
erros ou ignorados. Nenhum teste ou código das aplicações foi alterado.

Validação integrada da 4.4.3: datasource saudável via API, dois dashboards com
`provisioned=true` e 28 consultas PromQL aprovadas pelo `promtool` e consultadas
pela API de dados do Grafana. Trinta novas consultas elevaram o contador Banco
DUP de 1 para 31. Escrituração real produziu CONCLUIDO e rejeição confirmada
por Duplicata já escriturada. O p95 apareceu apenas após amostras suficientes.
Parada da Signatária foi refletida como `up=0` no Grafana; uma chamada real do
Banco DUP registrou INDISPONIVEL. Após reinício, `up=1` e integração recuperada.
Senha inicial privada, autenticação obrigatória e persistência após reinício
foram comprovadas sem excluir volumes. Dois novos testes HTTP de buckets e
seis testes nativos PromQL verificam a instrumentação e os indicadores.
Procedimentos, limites e resultados completos estão no
[guia de observabilidade](observabilidade.md#grafana-e-confiabilidade--entrega-443).

Build da 4.4.3: `clean build --console=plain` aprovado em **4min25s**, com ambos
os backends de monitoramento parados. XMLs confirmaram **324/324 testes**: 125
do Banco DUP e 199 da Signatária, incluindo **10 verticais**, zero falhas,
erros ou ignorados. São dois testes HTTP adicionais sobre o baseline de 322,
além dos seis casos PromQL nativos. A aprovação técnica final da 4.4.3 foi
confirmada após inspeção visual manual do responsável, que atestou o funcionamento
dos dashboards Saúde e integração e Operações de Duplicatas. O Computer Use não
realizou essa inspeção e não há screenshots automatizados dessa validação.

**Revisão consolidada local em 18/11/2026:** os três incrementos foram aprovados,
sem achados que exijam alterar a infraestrutura funcional. A inspeção visual dos
dois dashboards permanece confirmada manualmente pelo responsável.
Os seis testes PromQL passaram novamente com `prom/prometheus:v3.13.5` e foram
integrados ao job obrigatório `build-test`, nome `Build e testes`, no workflow
existente. A execução usa `promtool test rules` em container descartável, sem
rede, secrets ou serviços, e falha o job em caso de erro. Java 21, Gradle,
cache, resumo e publicação dos relatórios JUnit permanecem preservados.
Workflow validado com `actionlint 1.7.12`; as seis expressões de teste coincidem
com as dos dashboards. `git diff --check` aprovado e nenhum segredo adicionado.
Preserva-se o histórico de **324/324 testes Gradle**, incluindo dez verticais,
e **seis testes PromQL**; o build Gradle não foi repetido por não haver mudanças
Java ou na execução de seus testes. O **CI remoto ainda não foi validado**;
a entrega **não está integrada à `main`**. Esta revisão não criou commit, push ou PR.

**Encerramento remoto da 4.4:** PR #3 integrado à `main` no merge
`42be1338dce4cf305318779ce7ccf54b5bbd1796`. O CI de push desse SHA está concluído
com sucesso na execução [44280078489](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/44280078489).
Baseline pós-merge informado: 324 testes Gradle e seis testes PromQL aprovados.
Esse encerramento sucede os registros de revisão local acima.

### 4.5 — Continuous Delivery

**Histórico da revisão local.** Branch `feat/4.5-cd`, base
`42be1338dce4cf305318779ce7ccf54b5bbd1796` da `origin/main` atualizada por fetch.
O registro da aprovação técnica e o único commit local da 4.5.1 foram realizados
em `49c4c51cb9dfc12f50830d01167a77678ead53c7`. A 4.5.2 foi aprovada tecnicamente
em Code Review, incluindo a remediação, com autorização para um único commit
local. Push, PR, merge, publicação e deploy permaneciam fora do aceite daquela revisão.

- **4.5.1 — Empacotamento Docker: aprovada tecnicamente em Code Review, sem
  achados bloqueantes, versionada localmente em `49c4c51`.** Uma imagem por
  aplicação, build multi-stage com Wrapper e Java 21, JRE final fixado por digest,
  usuário não root, contexto restrito e configuração externa. Duas imagens
  construídas e validadas localmente; 324 testes Gradle e seis PromQL aprovados.
  Health, segurança básica, graceful shutdown e SHA-256 idêntico dos JARs
  recompilados verificados. Imagens exclusivamente locais; permanecem as
  ressalvas de CVEs, ARM64, autenticação local e ausência de teste completo do
  fluxo financeiro pelos containers, registradas no [guia de CD](continuous-delivery.md).
- **4.5.2 — Publicação: aprovada tecnicamente em Code Review, com commit local autorizado.** Workflow separado
  com `workflow_run` após CI de push aprovado da `main`, validação de repositório
  e ancestralidade, checkout do SHA exato, permissões mínimas e concorrência por
  commit. GHCR com tags somente `sha-<SHA completo>`, consulta antes de publicar,
  reuso validado das existentes e registro do digest. Build linux/amd64 e scan
  Trivy de SO/Java, com bloqueio CRITICAL; não modifica Dockerfiles ou CI.
  Na validação inicial não houve commit ou publicação, nem execução remota
  aprovada. Validação local: actionlint e 20 testes Python aprovados, dois builds
  amd64 com labels conferidas. Scan real encontrou quatro CRITICAL em Tomcat
  11.0.24 por imagem, além de HIGH em Jackson, bloqueando a publicação inicial.
  Remediação posterior: Boot 4.1.2, Tomcat 11.0.27 e Jackson 3.1.7/2.21.7,
  sem overrides. Build completo com 324 testes e seis PromQL aprovados;
  23 testes Python, incluindo os 20 originais. Novos scans sem CRITICAL/HIGH
  e guarda aprovada em ambas as imagens; 47 MEDIUM/13 LOW por imagem permanecem
  registrados, incluindo OpenTelemetry CVE-2026-118259. Health, segurança e
  graceful shutdown novamente verificados. O Code Review final aprovou o patch
  completo e a remediação; os 23 testes Python também passaram em execução
  independente do responsável. Naquele momento, a publicação e o funcionamento
  do workflow no GitHub e no GHCR ainda aguardavam validação. OpenTelemetry
  permanece pendente de avaliação para eventual implantação.
  Estratégia, testes, achados e limites no [guia de CD](continuous-delivery.md).
- **4.5.3 — Deployment remoto:** postergado deliberadamente para o final do
  projeto, sem contratação de infraestrutura. O escopo previsto inclui definir
  destino e custos antes de provisionar, consumir imagens por digest sem
  recompilar, configurar secrets por ambiente, validar health/smoke tests e
  ensaiar rollback compatível com migrations.

**Integração à `main`.** O PR #4 integrou o empacotamento Docker e o workflow de
publicação em `01783f8dc86f1abd100cecbb2f07a6cda443282b`. A publicação remota
das duas imagens no GHCR foi validada e os digests OCI estão no
[guia de CD](continuous-delivery.md#estratégia-e-limites).

## Entrega 5.1 — Motor de Elegibilidade de Duplicatas

**Aplicação:** `duplicata-escritural-financiamento-api`.

- **5.1.1:** motor determinístico e resultados estruturados, versionados em `7dd6060`.
- **5.1.2:** serviço de aplicação que avalia uma página por chamada, versionado em `3b022d8`.
- **5.1.3:** beans no perfil `local`, relógio UTC injetável e cobertura vertical
  com a Signatária real e PostgreSQL descartável. A capacidade é experimental,
  interna e transitória.

O build completo local aprovou 359 testes Gradle, incluindo 11 testes verticais,
sem falhas ou testes ignorados. Os seis testes PromQL também passaram.
A revisão consolidada aprovou tecnicamente a implementação da 5.1. O check
**Build e testes** do PR #5 passou na
[execução 46415870741](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46415870741).
A entrega foi integrada à `main` em `3fe10c90ab3b18fcd66cae1a35f99b2e0d1265bc`,
com [CI pós-merge aprovado](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46418400130).

As regras, a linguagem ubíqua e os limites da avaliação estão no
[documento de elegibilidade](elegibilidade-duplicatas.md).

### 5.1.5 — Otimização das instruções de engenharia

O [PR #6](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/6)
integrou a revisão do `AGENTS.md` em `5e46882accdbfb31881bd9d2adfdcee3ff2746d8`,
com [CI pós-merge aprovado](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46425577243).

## Entrega 5.2 — Concentração nominal por sacado

**Aplicação:** `duplicata-escritural-financiamento-api`. A capacidade é interna
ao perfil `local` e foi integrada à `main` em `f0135ca`, com
[CI pós-merge aprovado](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46485618167).

- **5.2.1:** contratos e cálculo nominal determinístico, aprovados e versionados localmente em `f50866f`.
- **5.2.2:** histórico de agendas em memória e reconciliação de cobertura por
  cliente e agenda, aprovados e versionados localmente em `1e0c816`.
- **5.2.3:** composição do histórico, da elegibilidade e da concentração,
  aprovada e versionada localmente em `d4eaf04`.
- **5.2.4:** fluxo vertical pelo contexto real do Banco DUP, posição calculável
  no simulador e documentação. Ajuste pontual restringe o diagnóstico de
  nominal irrepresentável a falhas aritméticas.

O build completo local aprovou 458 testes Gradle, incluindo seis novos testes
verticais de concentração, sem falhas, erros ou testes ignorados. Os seis
testes PromQL também passaram.

O cálculo descreve candidatas a financiamento em um universo histórico
declarado. [Concentração nominal por sacado](concentracao-nominal-por-sacado.md)

## Histórico de Liquidações

A capacidade interna do Banco DUP usa posições simuladas no perfil `local`.
Foi integrada à `main` pelo
[PR #8](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/8)
em `e0f3704`. O [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46906139377)
aprovou o build Gradle completo e os seis testes PromQL. A
[publicação automática](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46906851680)
das imagens do Banco DUP e da Signatária no GHCR foi concluída.

- Motor de reconstrução por duplicata, com liquidações e estornos, em `df8a664`.
- Histórico simulado e validação de completude, em `8c67c39`.
- Indicadores por sacador e sacado e composição do serviço interno, em `a5d47b9`.
- Validação vertical no contexto real do Banco DUP e documentação técnica.

O build limpo local aprovou 377 testes do Banco DUP, incluindo seis novos
verticais, e 199 testes da Signatária. Os seis testes PromQL também passaram.

[Histórico de Liquidações](historico-liquidacoes.md)

## Entrega 5.3 — Exposição de crédito contratada por sacado

A capacidade interna e experimental do Banco DUP analisa o saldo devedor de
principal de operações simuladas no perfil `local`. A entrega foi integrada
à `main` em 07/12/2026 pelo PR #10, no merge
`b077360d4ec243ac972c6feba6669941ae84edb0`.
[PR #10](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/10)

- **5.3.1 — Domínio e motor determinístico**, aprovados e versionados em
  `23f535094e822c4962e2c0fabeb917f4af7120e9`.
- **5.3.2 — Histórico simulado e validação de cobertura**, aprovados e
  versionados em `9f4fc2bf2a30173b9c59744a45bf164704c3031c`.
- **5.3.3 — Serviço de aplicação**, aprovado e versionado em
  `541d39753a0253ccaed5698290e1d2389cbede3c`.
- **5.3.4 — Validação vertical e documentação**, aprovadas e versionadas em
  `c7458fd6b2fff4cc918409594d332984556bacec`.

O CI pós-merge aprovou os 696 testes Java registrados nos relatórios JUnit
publicados, com 497 do Banco DUP e 199 da Signatária, sem falhas, erros ou
ignorados. Dos 120 testes de exposição, oito são os novos cenários verticais
no contexto real do Banco DUP. O teste de contexto compartilhado com o
histórico de liquidações confirmou a ausência dos componentes fora do perfil
`local`. Os seis casos PromQL também passaram.
[CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/47838858354)

O workflow pós-merge publicou no GHCR as imagens do Banco DUP e da
Signatária sob a tag `sha-b077360d4ec243ac972c6feba6669941ae84edb0`.
[Publicação no GHCR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/47839513691)

[Exposição de crédito contratada por sacado](exposicao-credito-contratada.md)

## Entrega 5.4 — Fundamentos da Signatária RDE e consulta de duplicatas

### Fundamentos integrados — 5.4.1 a 5.4.4

Os fundamentos da Signatária RDE foram concluídos e integrados à `main` em
08/12/2026 às 13:56:59 BRT pelo merge `2ad3936317e0ce330819cc0451a7695c4c72c6d0`.
A integração antecipada preservou os nove commits aprovados, antes da
implementação da Agenda Online.
[PR #12](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/12)

- **5.4.1 — Domínio de disponibilidade.** Avalia evidências independentes
  de situação, pagamento, comprometimento e bloqueios, com origem, identidade
  e validade. Evidências insuficientes levam a resultado indeterminado quando
  não há fato suficiente para determinar indisponibilidade. A capacidade é
  interna à Signatária. O contrato HTTP de consulta de duplicatas livres fica
  para a evolução da Agenda e das Carteiras.
- **5.4.2 — Diretrizes de aderência contratual à B3.** Os contratos públicos
  da B3 orientam o subconjunto implementado. O projeto distingue evidência
  oficial, interpretação e hipótese local e preserva os consumidores legados.
  [Instruções de engenharia](../AGENTS.md#aderência-aos-contratos-externos)
- **5.4.3 — Opt-in e Opt-out RDE.** Os sete endpoints locais cobrem informe,
  listagem, detalhe, confirmação ou recusa, cancelamento por Sacador,
  cancelamento por Financiador e consulta do processamento. A autorização
  depende da identidade dos participantes, da abrangência e da vigência.
  O processamento durável usa reservas, recuperação e retentativas. A
  auditoria associa o resultado do Opt-out efetivado pelo Sacador à evidência
  de ausência de impedimento. As migrations V4 a V7 persistem o domínio, os
  comandos e as referências públicas. O contrato possui OpenAPI local e foi
  exercitado com o agendador automático.
  [Opt-in RDE](opt-in-rde.md)
- **5.4.4 — IUD simulado.** A V8 atribui um IUD textual de 20 dígitos pelo
  PostgreSQL no momento da escrita efetiva e preenche as duplicatas históricas.
  A unicidade é local. O UUID técnico permanece como chave primária e nos
  contratos legados, que mantêm seus consumidores. As migrations V1 a V3
  permanecem preservadas.
  [Escrituração e IUD simulado](escrituracao-manual.md#identificador-único-da-duplicata--entrega-5442) · [Persistência e recuperação](processamento-assincrono-escrituracao.md#identidade-escritural-local) · [Autorização e consulta legadas](autorizacao-consulta.md)

A Signatária é simulada. A documentação pública da B3 fundamenta o subconjunto
RDE, com hipóteses de transporte registradas no guia de Opt-in. Os schemas
oficiais restritos ficaram sem verificação. O IUD usa um algoritmo local,
sem garantia de interoperabilidade. A entrega compreende simulação local,
sem integração ou homologação real com a B3 ou a Núclea.
[Evidências e lacunas contratuais do Opt-in RDE](opt-in-rde.md#lacunas-contratuais-remanescentes)

**Validação local aprovada.** Build completo com 497 testes Java do Banco DUP
e 453 da Signatária, total de 950, com zero falhas, erros ou ignorados. As
suítes específicas da 5.4.4.2 executaram 36 testes com PostgreSQL/Testcontainers.
Os seis casos PromQL passaram.

**Validação remota da `main`.** O build pós-merge e os seis casos PromQL
passaram. Os 60 XMLs JUnit publicados registram 497 testes no Banco DUP e 453
na Signatária, total de 950, com zero falhas, erros ou ignorados. São 254 testes
Java a mais que na baseline anterior de 696.
[CI pós-merge, tentativa 1](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48112259212) · [Relatórios de testes](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48112259212/artifacts/16190028665)

**Publicação no GHCR.** A execução pós-merge publicou as duas imagens com a
tag `sha-2ad3936317e0ce330819cc0451a7695c4c72c6d0`. Os jobs registraram os
digests abaixo. A implantação remota permanece postergada.
[Workflow de publicação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48112965934)

| Imagem | Digest registrado pelo GHCR |
| --- | --- |
| `ghcr.io/lildtz/duplicata-escritural-financiamento-api` | `sha256:f4fab7a102dd1a28ca8bd115f09cdff2059daa9321871951bab5ad5169b1b983` |
| `ghcr.io/lildtz/duplicata-escritural-signataria-api` | `sha256:b6c1b16ceb5f6628a5a77ab1d822cd677fd27e403e4b12a93f032a4eac73cdc6` |

### Agenda Online integrada — 5.4.5

A 5.4.5.1 especificou o recorte contratual e arquitetural. As entregas 5.4.5.2 a 5.4.5.4 foram integradas à `main` pelo [PR #14](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/14), no merge `68b937ede4d53db93b644bc2355a9bd3df7b79b6`. A V9 persiste o comando e os itens da fotografia da Agenda. A V8 continua responsável pelo IUD simulado, com os UUIDs legados preservados.

O contrato local disponibiliza solicitação, acompanhamento, listagem e detalhe. O processamento e as leituras protegidas dependem da concessão original, com revalidação transacional coordenada com Opt-out. O detalhe expõe a referência lógica da Carteira da Agenda. As consultas financeiras de Carteira e Unidades permanecem fora desse recorte. [Contrato, materialização e autorização](agenda-online.md)

- **CI pós-merge.** 1.054 testes Java e seis casos PromQL aprovados no marco da Agenda. [Build e testes](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48310824235)
- **Publicação.** Duas imagens publicadas no GHCR para o merge do PR #14. O deployment remoto permanece postergado. [Publicar imagens](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48311586864)

### Projeção estrutural de Carteira e Unidades — 5.4.6.2

A implementação original da 5.4.6.2 foi versionada em `eb0f66634c3be1b3ea349e024a8e2d37b13eab30`
na branch `feat/consultas-carteira-rde`. A consulta interna usa a fotografia
da Agenda, preserva a autorização pelo Opt-in original e oferece totais
nominais, agrupamento por estabelecimento e vencimento e busca por IUD.
O aceite original registrou 1.059 testes Java, seis casos PromQL e a regressão
V8 → V9.
[Projeção estrutural](agenda-online.md#projeção-estrutural-da-carteira-e-unidades)

Na reconciliação local com a `main`, o clean build aprovou 1.069 testes Java e a validação PromQL aprovou seis casos.

### Evidências financeiras e fotografia da Agenda — 5.4.6.3

A V10 registra a versão financeira no processamento e preserva um documento
tipado por item na transação de conclusão. A consulta interna distingue
fotografias legadas, medidas comprovadas, desconhecidas e contraditórias,
além de erros de persistência. O saldo é explícito e independente do nominal.
Os efeitos exigem cobertura, alocação e consolidação atestadas pela fonte.
A Carteira e as Unidades representadas divulgam totais internos somente
quando há cobertura integral para a medida. A 5.4.6.2 mantém sua consulta
nominal.

**Validação local.** O clean build aprovou 1.089 testes Java, com 497 no
Banco DUP e 592 na Signatária, e os seis casos PromQL passaram. Os testes
com PostgreSQL real verificaram a evolução V9 → V10 com dados legados,
o rollback da fotografia e do marcador, os dois fluxos de concorrência
com Opt-out e a imutabilidade após alteração do catálogo. Os casos
financeiros também cobriram pertença indeterminada, montantes sobrepostos
e suficiência por medida.

**Validação local das correções de revisão.** O clean build aprovou
1.100 testes Java e a validação PromQL aprovou seis casos. A suíte
focada aprovou 130 testes, incluindo os oito casos que reproduziram
falhas de coerência dos consolidados e de integridade na leitura.

A implementação foi aprovada em Code Review na feature `feat/consultas-carteira-rde`.
A 5.4.6.4 reaproveita a fotografia financeira no subconjunto HTTP local.
[Fotografia financeira](agenda-online.md#fotografia-financeira) ·
[ADR 0008](adr/0008-imutabilidade-da-fotografia-financeira-da-agenda.md)

### Consultas HTTP locais da Carteira — 5.4.6.4

A Signatária expõe no perfil `local` o resumo da Carteira e a busca de Duplicata por IUD
com totais da Unidade representada. As duas rotas compõem dados nominais
e financeiros na transação protegida pelo Opt-in original. O subconjunto
adota os §§ 8.2.4–8.2.5 do Manual de Operações B3 v5.1 como referência
e expõe medidas de principal com nomes próprios. Preserva V1 a V10 e
os contratos anteriores. O adapter do Banco DUP pertence à 5.4.7.

**Validação local.** O clean build aprovou 1.107 testes Java, com 497 no
Banco DUP e 610 na Signatária. Passaram também os seis casos PromQL e
97 testes focados. As suítes com PostgreSQL real verificaram o OpenAPI,
as seis rotas da Agenda, os estados financeiros, a paginação vazia e
a concorrência entre as novas consultas e o Opt-out.

**Integração e publicação.** A 5.4.6 foi integrada à `main` pelo
[PR #18](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/18),
no merge `67f41b0`. O mantenedor confirmou a aprovação do CI pós-merge e
a publicação das duas imagens no GHCR. A Wiki foi atualizada nas páginas
**Arquitetura**, **Capacidades e contratos**, **Fluxo da duplicata** e
[**Estado e roadmap**](https://github.com/Lildtz/duplicata-escritural-financiamento/wiki/Estado-e-roadmap).
[Consultas de Carteira](agenda-online.md#consultas-de-carteira) ·
[ADR 0009](adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md)

### Adapter RDE do Banco DUP — 5.4.7

Implementado no perfil `local` e aprovado em Code Review. A porta `GatewayRde` oferece
dez operações individuais do Financiador sobre Opt-in, Opt-out, Agenda e
Carteira. A decisão complementar ao ADR 0009 foi aprovada em Architecture
Review. A integração legada continua atendendo aos seus casos de uso.
[Adapter RDE](adapter-rde-banco-dup.md) · [ADR 0009](adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md#decisão-complementar-para-a-547)

**Validação local.** 139 casos focados no Banco DUP, incluindo transporte RDE,
legado, elegibilidade e observabilidade. O teste de telemetria RDE foi
revalidado isoladamente após ajuste na captura do teste. Passaram também
80 casos de contrato HTTP, OpenAPI e autorização na Signatária com PostgreSQL real.
Após os ajustes de Code Review, passaram 73 casos focados no Banco DUP
(27 do adapter RDE, 40 do adapter legado e seis de transporte HTTP).

**Integração e publicação.** A 5.4.7 foi integrada à `main` pelo [PR #20](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/20),
no merge `699467bc3ec646be40e84dd64dd4a5ebea5c8e6e`. O mantenedor confirmou
o sucesso do [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49300637054)
e a publicação das imagens do Banco DUP e da Signatária no GHCR, com a tag
`sha-699467bc3ec646be40e84dd64dd4a5ebea5c8e6e`. O deployment remoto permanece postergado.

A Wiki foi publicada em `333f962` nas páginas **Home**, **Arquitetura**,
**Capacidades e contratos**, **Fluxo da duplicata** e
[**Estado e roadmap**](https://github.com/Lildtz/duplicata-escritural-financiamento/wiki/Estado-e-roadmap).
A confirmação do CI e do GHCR foi acrescentada a **Estado e roadmap** em `6cb30a2`.

### Integração vertical RDE — 5.4.8

Aprovada em Architecture Review e em Code Review. O serviço interno do Banco DUP compõe as
operações do Financiador pela porta existente. Submissões e retomadas por
leitura são separadas. Correlação por identificador, orçamento por avanço e
revalidação na Signatária limitam o fluxo. O resultado composto preserva
versão, referência e medidas da fotografia por Carteira, Unidade e Duplicata.
[Jornada RDE](adapter-rde-banco-dup.md#jornada-do-financiador)

O cenário vertical inicializa o Banco DUP com a configuração real e chama o
JAR da Signatária em outra JVM. Só a Signatária usa o PostgreSQL do cenário.
A fixture escritura por HTTP, reinicia a Signatária sobre o mesmo banco
com as evidências fictícias e fornece o IUD de teste ao chamador. O Sacador
usa sua credencial para manifestar o aceite.

**Validação local.** Passaram 11 testes do serviço, 27 do adapter RDE,
20 de configuração e 11 da regressão vertical legada. O cenário vertical
RDE passou após alinhar a expectativa de acesso alheio ao HTTP 404 do
contrato. A verificação usou o Wrapper, filtros `--tests` e PostgreSQL real
nos dois cenários verticais.

**Integração e publicação.** A 5.4.8 foi integrada à `main` pelo [PR #22](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/22),
no merge `913a4cee132d584e18e8ea6e5e8e7d03a318ec8f`. O mantenedor
confirmou que o CI pós-merge e a publicação das imagens do Banco DUP e da
Signatária no GHCR foram concluídos com sucesso para esse merge. O deployment
remoto permanece postergado.

A Wiki foi publicada em `936f18a` nas páginas **Home**, **Arquitetura**,
**Capacidades e contratos**, **Fluxo da duplicata** e
[**Estado e roadmap**](https://github.com/Lildtz/duplicata-escritural-financiamento/wiki/Estado-e-roadmap).

### Correção temporal da Escrituração

O diagnóstico reproduziu dois mecanismos com PostgreSQL real. Um atraso de 9 ms manteve o comando `PENDENTE` sem tentativa. A 1 ns do limite, a seleção SQL e a decisão Java divergiram. A atribuição causal de episódios históricos específicos permanece indeterminada. A decisão aprovada para a correção está no [ADR 0004](adr/0004-politica-temporal-da-escrituracao.md).

Na correção, a Escrituração adotou o `Clock` injetado na admissão e nas decisões operacionais, com instantes truncados a microssegundos. O recebimento grava o mesmo instante no agendamento inicial, e T1 compara o mesmo instante no SQL e em Java. A duração da reserva e as esperas só aceitam valores representáveis em prazos persistidos. A data comercial permanece em UTC.

Os testes com PostgreSQL real cobrem desvios de relógio de ±9 ms, a seleção 1 ns antes do agendamento, na igualdade e 1 ns depois, e a expiração e recuperação no limite. A suíte focada também verifica retentativas, reservas obsoletas, idempotência, data comercial, JSON legado e a evolução V8 → V9.

Evidências locais da correção no [ADR 0004](adr/0004-politica-temporal-da-escrituracao.md). Antes da mudança, 8 dos 20 casos executados falharam como esperado. Após a mudança, os 57 testes focados, os 1.064 testes do build completo e os 6 casos PromQL passaram.

A correção foi integrada à `main` no [PR #17](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/17), no merge `d254d895770de54e21e5265928b959ac44110514`. O build completo e os seis casos PromQL passaram no [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48369557102), e as duas imagens foram publicadas no [GHCR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/48370264063).

### Autoridade temporal distribuída da Signatária

O [ADR 0010](adr/0010-autoridade-temporal-distribuida-da-signataria.md) foi
aprovado em Architecture Review em 15/12/2026. A implementação foi concluída
e integrada à `main` pelo [PR #32](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/32),
no merge [`c91cb62`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/c91cb629c85d6ead0e12801d517f7c30b3f14e1a).

O incremento 1, aprovado em Code Review na branch
`feat/autoridade-temporal-distribuida`, usa
`clock_timestamp()` na admissão e no processamento da Escrituração.
A criação da Outbox reaproveita o instante de admissão.
[Guia do processamento](processamento-assincrono-escrituracao.md)

A compilação e os 226 testes focados da Signatária passaram localmente.
A validação usou PostgreSQL real com dois contextos e relógios locais
divergentes, incluindo espera por lock no disparo por ID. A rodada também
cobriu os fluxos de Kafka, o histórico da autorização legada e a Agenda.

O incremento 2, aprovado em Code Review na mesma branch, usa a autoridade PostgreSQL
no relay da Outbox. A reserva confirma antes da publicação Kafka. Após o
ACK, o relay bloqueia a linha antes da captura temporal e confirma sob o
token e a vigência da reserva. Retenção e idade das pendências usam a
mesma fonte.

A suíte local do piloto Kafka passou com 11 casos em PostgreSQL e Kafka
descartáveis. A cobertura inclui expiração durante a espera pelo lock,
fencing, republicação após falha da fonte temporal no pós-ACK, retenção
e idade das pendências.

O incremento 3, aprovado em Code Review na mesma branch, usa a fonte PostgreSQL em
Opt-in, Opt-out e Agenda. Recebimento e manifestação mantêm a referência
original, e efetivação, autorização e revalidações observam o tempo após
os locks aplicáveis. A referência da fotografia é única por tentativa.
A listagem e o detalhe HTTP do Opt-in usam a mesma autoridade na
projeção da vigência. [Opt-in RDE](opt-in-rde.md#relógio-e-operação) ·
[Agenda Online](agenda-online.md#autorização-e-concorrência)

A compilação e os 338 testes focados de Opt-in e Agenda passaram. Com
PostgreSQL real e relógio local divergente, a validação HTTP cobriu
expiração durante espera pelo lock, estado `VENCIDO` e revogação após
Opt-out. A suíte também verificou fencing e rollback da materialização.

O incremento 4, aprovado em Code Review na mesma branch, usa a fonte PostgreSQL na
solicitação, decisão, revogação, autorização por página e projeção do
campo `vigente` do contrato legado. O `Clock` da JVM na Signatária
fornece apenas horários informativos dos metadados HTTP da Agenda.
[Autorização e consulta legadas](autorizacao-consulta.md)

A compilação e os 50 testes focados da autorização legada passaram.
Com PostgreSQL real, a validação cobriu limites de vigência, espera por
locks na decisão e na revogação, revalidação por página, relógio local
divergente e falha SQL injetada na fonte temporal.

A validação integrada na branch confirmou a fonte PostgreSQL nos pontos
de decisão, as amostras após os locks aplicáveis e a ausência de outra
autoridade operacional na revisão candidata. A publicação Kafka permanece
fora da transação de reserva e a autorização continua revalidada no banco.
O `CURRENT_TIMESTAMP` histórico da V2 permanece no schema. A admissão
preenche explicitamente o agendamento inicial com o instante da fonte.

O corte e o rollback foram ensaiados em PostgreSQL 18 e Kafka, com
o executável anterior e a candidata executados em sequência. Foram
recuperadas oito reservas expiradas e duas pendências de Escrituração
com Outbox. As quatro Duplicatas esperadas, os recibos idempotentes,
as autorizações e a fotografia produzida pela candidata foram preservados.
O schema V11 e seus checksums permaneceram iguais. A conferência temporal
bloqueou uma regressão simulada por comparação com um marco futuro.
[Corte e rollback](../infra/local/README.md#corte-e-rollback-da-autoridade-temporal)

O check **Build e testes** passou na revisão final do PR, com a correção
que preserva `estadoAutorizacao` nos logs estruturados.
[CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49604270628)

O mantenedor confirmou o CI pós-merge e a publicação das duas imagens no
GHCR para esse merge, com a tag
`sha-c91cb629c85d6ead0e12801d517f7c30b3f14e1a`.
[Publicação de imagens](continuous-delivery.md)

A sincronização e a troca real de primário seguem o procedimento
operacional no ambiente de destino. A separação de API e Worker
permanece planejada, com aceite operacional próprio.
[ADR 0007](adr/0007-topologia-operacional-api-worker.md)

### BootJARs da CI para publicação no GHCR

O [ADR 0011](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)
foi aprovado em Architecture Review em 15/12/2026. O primeiro incremento
foi integrado à `main` pelo [PR #34](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/34)
no merge [`5330b9a`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/5330b9abb0ab6840f796aa417ebb787da5d3eddd).
A CI desse push produziu os dois bootJARs com retenção de sete dias.
Foram conferidos os digests dos ZIPs e dos JARs, o SHA Git, o digest
do JDK, o ID de execução e a tentativa 1.
[CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49626131493) ·
[CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49627751353) ·
[Publicação com recompilação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49628857979)

O segundo incremento foi integrado pelo [PR #35](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/35)
no merge [`eef63da`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/eef63dafb143853de4920bc1af5a1684df3c0696).
O check **Build e testes** passou no PR e na `main`. A publicação consumiu os
dois bootJARs da tentativa 1 da CI de push, verificou os hashes e publicou
as duas imagens novas no GHCR. [CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49634767521) ·
[CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49636638656) ·
[Publicação no GHCR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49637730870)

O mantenedor aprovou o aceite operacional. A etapa de empacotamento levou
cerca de 6 s no Banco DUP e 8 s na Signatária, frente a cerca de 55 s e 58 s
na publicação do PR #34, que ainda recompilava os JARs. O deployment remoto
permanece postergado. A atualização de **Arquitetura** e **Estado e roadmap**
da Wiki está preparada em candidata local. [Encerramento do ADR](adr/0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md#encerramento-e-aceite-operacional) ·
[Digests e medição](continuous-delivery.md#aceite-operacional-do-adr-0011)

## Triagem nominal por IUD na Agenda Online

**Integração.** Architecture Review e Code Review aprovadas. O
[PR #44](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/44)
foi integrado à `main` no
[merge `eadf6ccfa18a441efcbd125742ccdeb2046517c0`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/eadf6ccfa18a441efcbd125742ccdeb2046517c0).

**Comportamento e limites.** No perfil `local`, o Banco DUP consulta um
IUD conhecido pela jornada RDE e aplica o motor experimental da 5.1 ao
valor nominal e ao vencimento do item, na data comercial da fotografia.
A Signatária revalida o Opt-in original nas leituras protegidas. O serviço
preserva os estados das medidas financeiras e as falhas tipadas. O resultado
é histórico e se limita a uma Duplicata por chamada. Disponibilidade jurídica,
valor financiável e aprovação de crédito exigem decisões e evidências próprias.
A [seleção nominal em lote](#seleção-de-carteira-por-iud-na-agenda-online)
foi integrada posteriormente.
[Triagem por IUD](elegibilidade-duplicatas.md#triagem-por-iud-na-agenda-online) ·
[Contrato de leitura](adapter-rde-banco-dup.md#triagem-nominal-por-iud)

**Validação local.** A compilação do Banco DUP e 292 testes focados passaram,
incluindo 16 casos da triagem, a regressão dos chamadores existentes e o
cenário vertical com API e Worker da Signatária e PostgreSQL descartável.
A fixture fornece o IUD após a Escrituração. O cenário verifica o item de
R$ 100,01 em uma Carteira de R$ 300,03, a busca autorizada sem item e o
bloqueio para outro Financiador e após Opt-out.

**CI e publicação.** O check obrigatório **Build e testes** passou na
revisão `7cc943289b63c6129c45e9aaaf1b818a62986efa`. A CI pós-merge passou
em `eadf6ccfa18a441efcbd125742ccdeb2046517c0`. A publicação no GHCR foi
concluída para esse merge. O deployment remoto permanece postergado.

**Wiki.** A triagem nominal por IUD consta em **Arquitetura**,
**Capacidades e contratos** e **Estado e roadmap** desde a revisão publicada
`00c9b50493fdd5339a4309a41d415177c1940e59`.

## Seleção de carteira por IUD na Agenda Online

**Integração.** O [PR #46](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/46)
integrou os três incrementos à `main` no
[merge `5a71fb7f5086bfb3f8abd79c95728f9e898cbb36`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/5a71fb7f5086bfb3f8abd79c95728f9e898cbb36).
A Architecture Review foi aprovada com condicionantes e os incrementos
foram aprovados em Code Review.

| Incremento | Comportamento integrado |
| --- | --- |
| 1. Consulta de múltiplos IUDs (`4d63d53`) | Resolve Agenda, detalhe e resumo uma vez. Consulta até 10 IUDs explícitos na mesma fotografia, reconcilia o nominal com o resumo e aplica um orçamento global. A Signatária revalida o Opt-in original a cada leitura protegida. [Consulta de múltiplos IUDs](adapter-rde-banco-dup.md#consulta-de-múltiplos-iuds) |
| 2. Seleção nominal e concentração (`9424ec4`) | Aplica a elegibilidade da 5.1 na data comercial da fotografia, ordena por vencimento e IUD e calcula a concentração por CNPJ completo do Sacado sobre o nominal selecionado. A elegibilidade indeterminada impede a composição e preserva os motivos. [Seleção nominal](elegibilidade-duplicatas.md#seleção-nominal-de-múltiplos-iuds) |
| 3. Integração vertical e documentação (`9d0cb16`) | Exercita a seleção pelo contrato HTTP e atualiza o [diagrama de componentes](arquitetura.md#banco-dup). |

**Evidências dos incrementos 1 e 2.** A verificação inicial da consulta
em lote passou em 74 testes focados. A revisão da reconciliação nominal
passou em 24 casos da consulta em lote. A seleção nominal passou em 158
testes focados, incluindo as regressões da jornada RDE, da elegibilidade
e da concentração histórica.

**Integração vertical.** Um cenário de `FluxoJornadaRdeVerticalTests` passou
com a API e o Worker da Signatária e PostgreSQL descartável. A fotografia
contém três duplicatas, com nominal de R$ 600,06. Dos três IUDs
solicitados, dois foram encontrados e selecionados por vencimento, com
nominal de R$ 400,04 e participações de 75% e 25% por Sacado. O IUD
ausente recebe motivo explícito. A duplicata de R$ 200,02 fora da lista
fica fora do denominador. Em nova seleção, o primeiro GET por IUD retorna
`200`, o Worker efetiva o Opt-out e o segundo GET retorna `404`. O lote
encerra com falha tipada, sem seleção parcial e sem emitir o terceiro GET.

**CI e publicação.** O check obrigatório **Build e testes** passou na
revisão do PR `9d0cb16817600a23cd90d46d43518ec997a707c5`. A CI pós-merge
foi aprovada e a publicação no GHCR foi concluída para o merge
`5a71fb7f5086bfb3f8abd79c95728f9e898cbb36`.
[Check do PR #46](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50070463958/job/154364310886)

**Limites.** A seleção é interna ao perfil `local` e cobre os IUDs
solicitados na fotografia histórica da Agenda. A enumeração integral
depende de um contrato que comprove a cobertura da Carteira. A
disponibilidade jurídica, o valor financiável e a aprovação de crédito
exigem evidências e decisões próprias.

**Wiki.** A consolidação da seleção nominal foi publicada em
`8bf3ed9384e47c89f22f26feff0fdbd873cd7fa0` nas páginas **Arquitetura**,
**Capacidades e contratos** e **Estado e roadmap**.

## Simulação de desconto de duplicatas escriturais

Os quatro incrementos foram integrados à `main` com os commits preservados.
[PR #48](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/48) ·
[Merge `1764c8515a6e64dc6594bddf1e6774815a39747b`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/1764c8515a6e64dc6594bddf1e6774815a39747b)

| Incremento | Escopo | Estado |
| --- | --- | --- |
| 1. Motor de desconto comercial simples | Cálculo determinístico por IUD, taxa mensal prefixada, dias corridos divididos por 30 e totais em centavos. | Implementado com Code Review aprovado. |
| 2. Composição RDE | Uma leitura em lote, seleção nominal, evidências financeiras por IUD e resultado de desconto antes de tributos e tarifas. | Implementado com Code Review aprovado. |
| 3. IOF e tarifas | IOF-Crédito por operação, tarifa explícita e líquido estimado quando as premissas forem suficientes. A decisão complementar do ADR 0012 registra o recorte fiscal e as condições para um caso futuro de CET. | Implementado com Code Review aprovado. |
| 4. Integração vertical e consolidação documental | Verificação da simulação completa pela fronteira RDE, incluindo valores monetários exatos, e consolidação da documentação da entrega. | Validação local e Code Review aprovados. |

[ADR 0012](adr/0012-simulacao-de-desconto-de-duplicatas.md) ·
[Contrato interno da simulação RDE](adapter-rde-banco-dup.md#simulação-de-desconto-por-iud)

**Validação local.** Os registros dos incrementos anteriores incluem 17 casos
do motor de desconto, 193 casos focados do incremento 2, 124 casos focados
do incremento 3 e 22 casos da suíte de custos após o ajuste de enquadramento.
As rodadas têm casos em comum. No incremento 4, foi executada apenas a
fixture `FluxoJornadaRdeVerticalTests`, com a API e o Worker da Signatária
e PostgreSQL descartável. A execução teve um teste aprovado.

O cenário normal usa taxa de 3% a.m., PJ no regime geral e tarifa explícita
de R$ 10,00. Dois IUDs com prazos de 14 e 15 dias entram no cálculo. Um
IUD solicitado está ausente. Uma duplicata de R$ 200,02 da mesma Unidade
de um item selecionado fica fora da lista e da base.

| Valor conferido na simulação | R$ |
| --- | ---: |
| Saldo remanescente selecionado | 400,04 |
| Encargo financeiro | 5,70 |
| Antecipação antes de tributos e tarifas | 394,34 |
| IOF diário | 0,46 |
| IOF adicional | 1,50 |
| Tarifa | 10,00 |
| Líquido estimado | 382,38 |

O HTTP registrou seis GETs em uma jornada bem-sucedida, com uma chamada
para lista, detalhe e resumo e uma por IUD solicitado. Com Opt-out efetivado
após o primeiro GET por IUD, o segundo retorna `404`. A chamada encerra sem
buscar o terceiro IUD ou devolver cálculo parcial.

**CI e publicação.** O check obrigatório **Build e testes** passou na revisão
`6e097f99d01eb58216fc0849b7e0e14236aaa611` do PR. A CI pós-merge foi aprovada e
a publicação das imagens no GHCR foi concluída para `1764c85`. O deployment
remoto permanece postergado.
[Check do PR #48](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50127413458/job/154565317030)

**Wiki.** A atualização foi preparada sobre a revisão publicada
`8bf3ed9384e47c89f22f26feff0fdbd873cd7fa0` para **Home**, **Fluxo da duplicata**,
**Arquitetura**, **Capacidades e contratos** e **Estado e roadmap**. A candidata
aponta para o ADR, o contrato interno e as evidências desta seção. A publicação
depende da integração desta consolidação documental e de autorização específica.

## Planejamento inteligente de financiamento

O incremento 1 do ADR 0021 foi aprovado em Code Review. O caso de uso interno do Banco DUP
busca uma composição para atingir um valor líquido estimado, respeitando o
teto de concentração nominal por Sacado e o vencimento máximo individual
quando informados. A busca usa até dez IUDs informados de uma fotografia
autorizada. O build local do incremento 1 passou com 716 testes. Após o ajuste
final das fixtures, a rodada focada passou com 124 testes, incluindo 14 do
planejador. [Evidências do incremento 1](adr/0021-planejamento-inteligente-de-financiamento.md#verificação-local-do-incremento-1)

O incremento 2 foi aprovado em Code Review. O MCP HTTPS anuncia e executa simulação
e planejamento conforme o escopo do token, com autorização da Agenda
e revalidação do Opt-in. As fixtures HTTPS geram os resultados estruturados
para o painel do incremento 3. A suíte local aprovou 97 testes,
incluindo os dois fluxos verticais.
[Contrato MCP](adr/0021-planejamento-inteligente-de-financiamento.md#evolução-do-mcp-e-da-cli) · [Verificação local](adr/0021-planejamento-inteligente-de-financiamento.md#verificação-local-do-incremento-2) · [Respostas fictícias](adr/0021-planejamento-inteligente-de-financiamento.md#respostas-fictícias-para-as-evidências-visuais)

O incremento 3 foi aprovado em Code Review e conclui a entrega técnica do ADR 0021.
Os dois P2 foram encerrados após 173 testes focados offline com modelos simulados.
A interpretação e a descoberta MCP compartilham o prazo de 30 segundos e a CLI
rejeita motivos de insuficiência incompatíveis com as premissas e as evidências.
A CLI aceita planejamento em
texto ou JSON com confirmação explícita e validação da resposta estruturada.
O relatório HTML é reproduzível com as fixtures HTTPS e as cinco capturas PNG
mostram objetivo atingido, insuficiência, concentração excedida, indeterminação
e consulta bloqueada. [Verificação local](adr/0021-planejamento-inteligente-de-financiamento.md#verificação-local-do-incremento-3) · [Guia e imagens](evidencias/planejamento-financiamento/README.md)

**Integração e publicação.** O [PR #70](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/70) integrou os três incrementos à `main` no merge `f32fa71c0ea2df4b6cbb7fc61e1548ee6a47a0d1`. A CI pós-merge passou e as três imagens foram publicadas no GHCR. O deployment remoto permanece postergado. Os ensaios de planejamento com modelos reais seguem pendentes. [Aceite técnico e pendências](adr/0021-planejamento-inteligente-de-financiamento.md#integração-e-publicação) · [Publicação](continuous-delivery.md#publicação-no-merge-do-adr-0021)

**Wiki.** Proposta preparada para **Arquitetura**, **Capacidades e contratos** e **Estado e roadmap**, com as cinco capturas versionadas no merge do PR #70. A publicação aguarda autorização própria.

## Orquestração inteligente de ferramentas

O [PR #72](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/72) integrou os três incrementos à `main` no merge `2d3d329a000137050a52a5a25ddce405935bc002`. O check **Build e testes** foi aprovado na CI pós-merge. A publicação no GHCR foi concluída para Banco DUP API, Signatária API e Signatária Worker. O deployment remoto permanece postergado. [ADR 0022](adr/0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md#integração-e-publicação)

O modo optativo `--auto` sugere uma simulação ou um planejamento e mostra as premissas para confirmação. Ollama é o padrão. Luna e Terra exigem seleção explícita de OpenAI, e Terra fica restrito ao piloto assistido com teto de US$ 0,05. [Guia do agente](agente-financiamento.md#piloto-assistido-com-terra)

**Avaliação operacional.** O Terra v4 atendeu a **36/36 critérios**, incluindo sete cenários críticos em três amostras. Nos mesmos 16 casos da etapa parcial do Luna, o Terra atendeu a 16 critérios e o Luna a 13. O ganho de três propostas fiéis veio com maior custo estimado e latência. O ensaio com Ollama real segue pendente para qualidade semântica e integridade da janela de contexto. [Evolução e comparação](evidencias/orquestracao-financeira/README.md#evolução-das-avaliações)

**Wiki.** Proposta para **Capacidades e contratos**, **Arquitetura** e **Estado e roadmap** preparada com imagens da revisão integrada. A publicação aguarda autorização própria.

## Explicabilidade dos resultados financeiros

O ADR 0023 foi aprovado em revisão arquitetural. O incremento 1 está tecnicamente concluído, com Code Review aprovado e P2 encerrado. O [PR #74](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/74) integrou o incremento 1 à `main` no merge `20e09bd015222f0cfda0642761266bd2834012ab`. A CI pós-merge aprovou **Build e testes** e o GHCR publicou as três imagens da plataforma. A CLI exibe resumo determinístico optativo com `--resumo` na simulação, no planejamento e em `--auto`. O texto usa o mesmo resultado validado que alimenta o JSON. As evidências cobrem líquido calculado, antecipação sem líquido, meta insuficiente com diagnóstico e consulta bloqueada. Os incrementos 2 e 3 dependem de demonstração de benefício adicional para o público de negócio em relação ao resumo Java e de nova revisão. [ADR 0023](adr/0023-explicabilidade-dos-resultados-financeiros.md) · [Capturas e reprodução](evidencias/explicabilidade-financeira/README.md) · [Publicação](continuous-delivery.md#publicação-no-merge-do-adr-0023)

**Wiki.** Proposta com as quatro capturas preparada para aprovação. [Texto proposto](evidencias/explicabilidade-financeira/proposta-wiki.md)

## Evoluções previstas

As capacidades abaixo sucedem os incrementos planejados da Entrega 5.4. Sua prioridade e numeração serão revisadas conforme o estado da plataforma.

### Domínio de financiamento

#### Interface conversacional do Agente de Financiamento

Os três incrementos do ADR 0025 foram integrados à `main` pelo [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78) no merge `313c4e504ff602e4a6e34ef6e909524a0ed2987d`, com CI pós-merge aprovada e publicação da plataforma no GHCR concluída. A entrega cobre simulação, planejamento por MCP HTTPS, retomada explícita e navegação ao registro independente após um planejamento atendido. As capturas usam modelo simulado e mostram o registro confirmado e o bloqueio após Opt-out. O aceite operacional com modelos reais segue pendente. [ADR 0025](adr/0025-interface-conversacional-do-agente-financiamento.md) · [Jornada integrada e reprodução](evidencias/interface-conversacional/registro/README.md)

#### Registro de intenção de financiamento

Os incrementos 1 e 2 foram integrados à `main` pelo [PR #76](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/76) no merge `7907d58ad66ca243b77c9924a60e5af16df80abe`. A CI pós-merge aprovou **Build e testes**, e os jobs de publicação no GHCR concluíram para Banco DUP API, Signatária API e Signatária Worker. O deployment remoto segue postergado. [CI #157](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/52824574107) · [Publicar imagens #81](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/52825654965) · [Continuous Delivery](continuous-delivery.md#publicação-no-merge-do-adr-0024)

Os incrementos 1 e 2 do ADR 0024 foram aprovados em revisão arquitetural e em Code Review, com os respectivos P2 encerrados. A interface web local permite preparar e revisar uma composição, registrar interesse no financiamento e recuperar o protocolo após novo login. O Banco DUP verifica novamente a autorização da Agenda antes de registrar o protocolo em sua própria base. A recuperação é uma leitura autorizada no Banco DUP. OIDC e exposição via MCP dependem de revisão própria. [ADR 0024](adr/0024-registro-de-intencao-de-financiamento.md) · [Capturas e reprodução](evidencias/registro-intencao-financiamento/README.md)

#### Demais evoluções previstas

- Integração da análise de exposição contratada com dados de operações reais
  do Banco DUP e evidência de cobertura do universo analisado.
- Ingestão de agendas por arquivos e enumeração online da Carteira condicionadas a contratos que comprovem cobertura.
- Integração do histórico de liquidações com a Signatária, condicionada a
  autoridade da origem, autorização de acesso e cobertura comprovada.
- Precificação e limites.
- Ciclo de vida das operações.
- Tratamento de concorrência e idempotência.

### Resiliência e observabilidade

- Expansão das métricas e do rastreamento fundamental da 4.2 quando houver novos casos de uso.
- Políticas de retry quando justificadas.
- Circuit breaker quando necessário.
- Testes de degradação e indisponibilidade.

### Evolução da persistência do Opt-in

**Situação.** Os três incrementos foram aprovados em Code Review e integrados
à `main` pelo PR #26 no merge `256b646`. O mantenedor confirmou a aprovação do
check **Build e testes** para a revisão candidata `651160a`. [PR #26](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/26) ·
[Merge](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/256b646ca95bd744421b963c3c8ca83cf75f2a12)

O primeiro incremento centraliza em Java a vigência civil e a relação entre
tipos de recibo e papéis autenticados. A listagem mantém página e contagem na
mesma instrução PostgreSQL. O segundo migra as operações convencionais do
Opt-in para Spring Data JPA, com versionamento otimista e escrita na mesma
transação do processamento JDBC. O terceiro adota `PESSIMISTIC_READ` na
Agenda e preserva `FOR UPDATE` nativo no Opt-out para manter a exclusão contra
`FOR KEY SHARE`. [Opt-in RDE](opt-in-rde.md#referências-públicas-e-paginação) ·
[Autorização da Agenda](agenda-online.md#autorização-e-concorrência)

A validação local com PostgreSQL real aprovou 95 casos focados no primeiro
incremento, 95 no segundo e 31 no terceiro. Após o ajuste de referências
nulas no segundo incremento, os dois casos afetados passaram novamente.
As rodadas têm casos em comum. A cobertura inclui precisão temporal,
paginação, isolamento dos recibos, conflito de versão, rollback entre JPA e
JDBC, reconstituição do cancelamento histórico e concorrência entre Agenda e
Opt-out.

O mantenedor confirmou o sucesso do CI pós-merge e da publicação das imagens
no GHCR para o merge `256b646`. A Wiki foi publicada em `052ff1b` nas páginas
**Arquitetura**, **Capacidades e contratos** e **Estado e roadmap**.

### Persistência da admissão da Escrituração

A inserção idempotente passa a usar SQL nativo no repositório Spring Data
JPA. A contagem de linhas identifica o vencedor que pode registrar a Outbox
habilitada. A leitura do recibo persistido continua na mesma transação
`READ COMMITTED`. A mudança foi aprovada em Code Review e integrada à
`main` pelo PR #28 no merge `0930b90`. O check **Build e testes** passou
na revisão candidata `3e120b14`. [PR #28](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/28) ·
[Merge](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/0930b900410927375bd17ed2a027d86eb5b3dff1) ·
[Processamento assíncrono](processamento-assincrono-escrituracao.md) ·
[ADR 0006](adr/0006-publicacao-duravel-e-idempotencia.md#implementação-do-piloto)

Passaram 10 casos focados com PostgreSQL real, incluindo dois com Kafka.
A validação cobriu recibo do vencedor, conflito de conteúdo, isolamento
por Sacador, JSONB histórico, rollback da admissão e a mesma identidade
entre processamento e Outbox.

O mantenedor confirmou o sucesso do CI pós-merge e da publicação das imagens
no GHCR para o merge `0930b90`. A Wiki foi publicada em `9c785b6` nas páginas
**Arquitetura** e **Estado e roadmap**, com o diagrama distinguindo JDBC no
relay e JPA no processamento da Escrituração.

### Persistência da consulta da Escrituração para a Agenda

A Architecture Review aprovou manter `JdbcClient` em
`ConsultaEscrituracaoAgenda`. A consulta projeta os fatos em uma única
instrução PostgreSQL e lê somente os campos necessários do JSONB,
inclusive no formato histórico. A revisão estática confirmou essa
vantagem sobre a leitura do documento inteiro. A projeção SQL nativa
via Spring Data JPA ficou sem benefício técnico demonstrado.
[Guia da Agenda](agenda-online.md#fronteiras-e-identidades)

### Encerramento da revisão de persistência da Signatária

A Architecture Review encerrou a avaliação seletiva de persistência e
aprovou manter JDBC em `RepositorioProcessamentoOptIn` e
`RepositorioAgenda`. A escolha preserva os recibos retornados na inserção,
a seleção concorrente, as atualizações condicionais e a gravação atômica
do lote e da conclusão da Agenda. A revisão estática identificou o custo
de novos mapeamentos e a necessidade de conservar o SQL específico de
PostgreSQL nos caminhos críticos.

O resultado consolida Spring Data JPA nas operações convencionais do
agregado Opt-in e SQL nativo via Spring Data JPA na admissão idempotente
da Escrituração. JDBC atende às filas de Opt-in e Agenda, à projeção da
Escrituração para a Agenda e à gravação e leitura da fotografia.
[Opt-in RDE](opt-in-rde.md#processamento-interno-dos-comandos) ·
[Agenda Online](agenda-online.md#processamento-assíncrono)

### Eventos e consistência distribuída

- **Piloto Kafka de Escrituração — aprovado em Code Review em 14/12/2026 e integrado à `main` pelo PR #24 no merge `9e1993c`.** A Signatária grava comando e Outbox juntos, publica por polling e conserva uma única política de processamento e retentativas em PostgreSQL. A verificação cobre redelivery, falhas entre ACK e marcação e entre commit e offset, além da continuidade do REST durante indisponibilidade do broker. O piloto original operava em uma JVM da Signatária e segue optativo no perfil `local`. O corte para múltiplas JVMs segue os ADRs 0007 e 0010. [PR #24](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/24) · [Merge](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/9e1993cb44facaacabd48e4032906aa962f2e186) · [Fluxo do piloto](processamento-assincrono-escrituracao.md#piloto-com-kafka)
- **ADR 0007 — integração à `main` e aceite operacional concluídos.** O PR #37 integrou a biblioteca interna e os bootJARs independentes da Signatária no merge `46af3d8`. O check **Build e testes** passou e o GHCR publicou três imagens da tentativa 1 da CI de push. [Encerramento e referências](adr/0007-topologia-operacional-api-worker.md#encerramento-e-aceite-operacional) · [Digests e proveniência](continuous-delivery.md#publicação-verificada-do-adr-0007)
- **Validação complementar do ADR 0007.** A drenagem ativa da varredura de Escrituração por SIGTERM e a retomada da pendência foram comprovadas com Kafka desabilitado. [Ensaio e limites](adr/0007-topologia-operacional-api-worker.md#drenagem-ativa-do-worker)
- **Hardening do PR #41 integrado.** O Temurin `21.0.13.1+2` corrigiu
  `CVE-2026-136270` nas três imagens. No Worker, as constraints de LZ4 e
  Snappy corrigiram `CVE-2026-106451`, `CVE-2026-108106` e `CVE-2026-93451`.
  O check **Build e testes** passou na segunda tentativa da CI do PR, com
  1.179 casos JUnit aprovados, e na tentativa 1 da CI de push. O Trivy pós-merge
  confirmou a ausência dos quatro achados originais e registrou novos achados
  de SO na triagem complementar. Remover as constraints quando um patch do
  Spring Boot `4.1.x` resolver ambos os codecs para versões corrigidas, com
  verificação do grafo, do bootJAR, do Trivy e do piloto.
  [Evidências do PR #41](continuous-delivery.md#hardening-de-segurança-do-pr-41) ·
  [Remoção das constraints](continuous-delivery.md#correção-temporária-dos-codecs-kafka-do-worker)
- **Triagem complementar.** A `CVE-2026-8926` é não aplicável aos pacotes curl
  inventariados em Noble, conforme a Canonical e o projeto curl. Para a
  `CVE-2026-150246` em `shadow`, aguarda-se base oficial Noble corrigida.
  O aceite temporário proposto se limita aos digests listados no guia e aos
  ambientes locais ou de teste com controles efetivos comprovados. A aprovação
  explícita do mantenedor está pendente, com revisão proposta em **24/12/2026**
  e expiração em **31/12/2026**. Novos digests ou ambientes exigem decisão própria.
  [Triagem de curl e fontes](continuous-delivery.md#triagem-da-cve-2026-8926) ·
  [Digests e condições de aceite](continuous-delivery.md#aceite-temporário-proposto-da-cve-2026-150246)
- **Manutenção preventiva.** Revisar mensalmente e antes de promover imagens.
  Priorizar por severidade, exposição, exploração e disponibilidade de correção.
  O guia define o registro de decisões de risco, o reuso de evidências e a
  validação proporcional. [Política de vulnerabilidades](continuous-delivery.md#manutenção-preventiva-e-tratamento-de-vulnerabilidades)
- A evolução da mensageria para outros processamentos exige consumidor e benefício comprovados. Um futuro fluxo financeiro durável do Banco DUP depende da integração RDE e de caso de uso próprio. Kafka, persistência, Outbox, Inbox e modelos de domínio são internos a cada instituição.

O [ADR 0005](adr/0005-independencia-institucional-e-mensageria-interna.md) formaliza as fronteiras institucionais. O [ADR 0006](adr/0006-publicacao-duravel-e-idempotencia.md) detalha o piloto e o [ADR 0007](adr/0007-topologia-operacional-api-worker.md) registra as etapas e os critérios de aceite da separação operacional.

A candidata da Wiki atualiza **Arquitetura** e **Estado e roadmap** a partir de
`db03e10` e registra a integração e o aceite do ADR 0007. A publicação aguarda
autorização.

**Validação local.** Seis cenários com Kafka e PostgreSQL reais passaram na
revisão final do piloto. Foram validados rollback e admissão concorrente,
republicação e fencing, redelivery após commit e antes do offset, corrida
com a varredura, falha da DLT e indisponibilidade do broker. As suítes focadas
de processamento, HTTP e persistência da Escrituração passaram em conjunto
na rodada anterior, com 59 testes. A CI cobre a regressão completa da revisão candidata.

Após a revisão, passaram os cenários focados de relay e consumidor sem
varredura, de timeout real no PostgreSQL com offset pendente e sem DLT e
de disputa entre o consumo Kafka e a varredura.

O check **Build e testes** do PR #24 falhou em 61 casos após a V11. A chave
estrangeira de `outbox_escrituracao` impediu o `TRUNCATE` das duas suítes de
Agenda, que não incluíam essa tabela. O teste de reinício ainda esperava a V10.
[Log do check](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49335403741/job/151822365762)

A correção, aprovada em Code Review, incluiu a Outbox na limpeza de teste e
atualizou a verificação do reinício para a V11. A execução focada com PostgreSQL
real via Testcontainers aprovou os 61 testes afetados, sendo 19 em
`AgendaPersistenciaTests`, 41 em `ProcessamentoAgendaTests` e um em
`ReinicioAutorizacaoTests`.

O mantenedor confirmou a aprovação do check **Build e testes** para a revisão
candidata com a correção (`a59bd9a`). Para o merge `9e1993c`, confirmou o sucesso
do CI pós-merge e da publicação das imagens no GHCR.

A Wiki foi publicada em `8016197` nas páginas **Home**, **Arquitetura**,
**Capacidades e contratos** e **Estado e roadmap**, com a restrição a uma única
JVM da Signatária e as confirmações pós-merge do mantenedor.

### MCP Server

**Integrado à `main` pelo [PR #52](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/52).** Adapter de entrada no
executável `duplicata-escritural-financiamento-api`, com Streamable HTTP
sem estado de sessão. A primeira ferramenta, `simular_desconto_duplicatas`,
reutiliza o caso de uso do [ADR 0012](adr/0012-simulacao-de-desconto-de-duplicatas.md).

A atualização independente para
[Spring Boot 4.1.4](continuous-delivery.md#atualização-do-spring-boot-para-414)
foi concluída no merge `1e7d923`, base do primeiro incremento do MCP.
O [ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md)
formaliza a topologia, os controles e o recorte de cada incremento.

O merge `e54f570` passou na CI pós-merge. No GHCR, a guarda bloqueou o
Banco DUP por divergência de identidade ou versão de
`nimbus-jose-jwt-10.9.1.jar` e as duas imagens da Signatária por inventário
Java incompleto. A investigação segue postergada.
[Evidências de CI e publicação](continuous-delivery.md#encerramento-de-security-e-publicação-do-mcp-server)

| Incremento | Condição de aceite | Estado |
| --- | --- | --- |
| 1. Transporte e segurança | Ativação local explícita, cadeia dedicada, descoberta de metadados, limites de concorrência e tamanho de requisição e proteção do payload nos logs. | Aprovado em Code Review e integrado. |
| 2. Ferramenta e autorização | Expor `simular_desconto_duplicatas` com vínculos provisionados, autorização anterior à consulta e orçamento RDE controlado pelo servidor. | Aprovado em Code Review e integrado. Testes HTTP com gateway simulado, incluindo rejeição de argumentos ausentes ou nulos com zero chamadas RDE. |
| 3. Validação vertical | Validar inicialização, descoberta e execução por HTTPS, simulação do ADR 0012, saturação concorrente, prazo RDE e Opt-out entre leituras, com a Signatária real da fixture. | Aprovado em Code Review e integrado. [Evidências](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md#validação-vertical) |

**Wiki.** Atualizações preparadas para **Arquitetura**, **Capacidades e contratos**
e **Estado e roadmap**, com a integração do MCP local e o registro dos
bloqueios de publicação. A publicação documental aguarda autorização própria.

### Agente de financiamento

**Componente:** `duplicata-escritural-agente-financiamento`

O incremento 1, aprovado em Code Review, implementa a descoberta autenticada da ferramenta e de seus
schemas por HTTPS, com Spring AI e um modelo simulado no teste de contrato.
O incremento 2, aprovado em Code Review, acrescenta a interpretação com modelo simulado,
a validação, a confirmação explícita e a execução de uma simulação via MCP.
O incremento 3 integra Ollama local com `qwen2.5:1.5b` e foi aprovado em Code Review,
com aceite operacional com LLM real pendente por limitação de RAM. O Banco DUP mantém os cálculos
financeiros em Java determinístico. [ADR 0014](adr/0014-agente-local-de-financiamento.md) ·
[Execução local](agente-financiamento.md)

O [PR #54](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/54) integrou os três incrementos à `main` no merge `089252c21c0c7403ea7d0c0fd1d299af02c4175d`, com CI pós-merge aprovada. O workflow de publicação das imagens da plataforma terminou com falha, com digests da revisão sem confirmação. [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50418460891) · [Publicar imagens](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50419290486)

**Wiki.** Atualização preparada para **Home**, **Arquitetura**, **Capacidades e contratos** e **Estado e roadmap**, sobre a revisão publicada `8f4a87eb711d37855736299ee3f2928345a9f6b3`. A proposta sincroniza os diagramas e registra a implementação, o aceite, a publicação e a evolução planejada. A publicação documental aguarda autorização própria.

### Múltiplos provedores de LLM

Evolução aprovada em Architecture Review para o Agente de Financiamento. O primeiro
incremento isolou a construção do Ollama e foi aprovado em Code Review, com
[50 testes focados aprovados](adr/0015-provedores-llm-agente-financiamento.md#evidências-do-incremento-1).
O incremento 2 seleciona um provedor por execução, com Ollama local como
padrão e OpenAI mediante habilitação explícita. Falhas encerram a jornada
sem reenvio ou fallback. O incremento 3 revalida a jornada comum com modelos
simulados e aplica 30 s compartilhados entre descoberta MCP e interpretação.
O incremento foi aprovado em Code Review, com
[12 casos focados aprovados](adr/0015-provedores-llm-agente-financiamento.md#evidências-do-incremento-3).

O [PR #56](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/56)
integrou os três commits à `main` no merge `97c1c407e459bdea737032f34c4986b582283a3e`.
O check **Build e testes** da revisão candidata e a CI pós-merge foram aprovados. O primeiro ensaio OpenAI teve aceite parcial.
O ensaio com Ollama real e o aceite operacional completo seguem pendentes. [CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50523446974) ·
[ADR 0015](adr/0015-provedores-llm-agente-financiamento.md#integração-publicação-e-aceite-operacional)

### Recuperação da publicação no GHCR

O PR #57 (`e4b34d42267ee5b691841ec0496fede909ed588d`) recuperou a cobertura
Java e publicou o par API/Worker da Signatária. Nas publicações anteriores
dos PRs #54 a #56, a F01 bloqueou as três imagens. O Banco DUP permaneceu
bloqueado no PR #57 pela reconciliação dos componentes do JAR Nimbus. A
correção da F01 foi aprovada em Code Review após 37 testes das guardas e
validação com os três relatórios arquivados do PR #57.

O PR #58 integrou a correção em `fdf544f467f16983cbcd23da2bd2eaf4f23442d0`.
O **aceite operacional foi concluído** com os três digests confirmados no
GHCR, incluindo o par API/Worker da Signatária, a partir da tentativa 1 da
CI `50824243602`. A CLI é distribuída como bootJAR.
[Digests, guardas e proveniência](continuous-delivery.md#aceite-operacional-da-recuperação-do-ghcr)

### Consulta regulatória com RAG

Os três incrementos foram integrados à `main` pelo PR #60 no merge
`16df3a5cd4e8ec4475b1f8f9182334f0ccd6668e`. A CI pós-merge foi
aprovada e a publicação das imagens da plataforma no GHCR foi concluída.
[Encerramento do ADR 0016](adr/0016-consulta-regulatoria-local.md#encerramento-da-entrega)

O [ADR 0016](adr/0016-consulta-regulatoria-local.md) aprova a capacidade
`duplicata-escritural-regulacao-mcp`. O incremento 1 foi aprovado em
Code Review. A [CLI local](consulta-regulatoria.md) consulta um catálogo
revisado com notas e referências sobre Opt-in, Opt-out e Agenda Online.
As oito evidências regulatórias tiveram seus hashes de origem conferidos. A suíte focada
aprovou 15 testes após a correção que separa vigência documentada de
cobertura temporal verificada. [Evidências](adr/0016-consulta-regulatoria-local.md#evidências-do-incremento-1)

A primeira etapa do incremento 2 foi aprovada em Code Review. A recuperação
semântica optativa com índice local reconstruível passou no build offline e
em 23 testes, incluindo o contrato HTTP simulado de embeddings. A calibração e
o aceite operacional com modelo real estão pendentes. A segunda etapa, com
síntese local optativa e validação das referências pelo catálogo, foi aprovada
em Code Review. Passaram 24 testes focados após as correções de contexto
temporal e validação de tipos JSON. O aceite operacional inclui qualidade, abstenção e execução
sequencial da recuperação e da síntese dentro do prazo compartilhado de 30 s.
[ADR 0016](adr/0016-consulta-regulatoria-local.md#segunda-etapa-do-incremento-2)

A primeira etapa do incremento 3 foi aprovada em Code Review. O subprocesso MCP
`stdio` expõe `consultar_regulacao` com resultado estruturado. O build e a
instalação offline passaram com 50 testes, incluindo o transporte stdio real
com Ollama simulado. [Evidências no ADR 0016](adr/0016-consulta-regulatoria-local.md#primeira-etapa-do-incremento-3)

A segunda etapa foi aprovada em Code Review e conclui tecnicamente a capacidade
de consulta regulatória. Os builds offline passaram com 26 testes no agente e
50 no servidor, incluindo stdio real, encerramento por prazo e regressões
financeiras com modelos simulados. O aceite operacional com modelos reais
permanece pendente, incluindo calibração e comparação da recuperação em português,
avaliação da síntese e medições de RAM, paginação e latência em CPU.
[Evidências no ADR 0016](adr/0016-consulta-regulatoria-local.md#segunda-etapa-do-incremento-3)

### Memória conversacional de sessão

Os três incrementos foram integrados à `main` pelo [PR #62](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/62).
A CI pós-merge foi aprovada e a publicação da plataforma no GHCR foi concluída
para `9d718361a2c1a889f3a8297dc290529746d2d7c4`. A sessão financeira é optativa,
limitada à CLI e isolada da consulta regulatória.
[Entrega do ADR 0017](adr/0017-memoria-conversacional-do-agente-financiamento.md#integração-e-aceite-operacional)

| Incremento | Estado |
|---|---|
| 1. Modo interativo e ciclo de vida | Aprovado em Code Review. Build offline do bootJAR, 32 testes do agente e 3 regressões HTTPS aprovados com modelos simulados. [Evidências](adr/0017-memoria-conversacional-do-agente-financiamento.md#aceite-do-incremento-1) |
| 2. Retomada explícita | Aprovado em Code Review. BootJAR gerado offline, com 40 testes do agente, 31 testes HTTPS e 1 teste vertical aprovados com modelos simulados. A validação cobriu expiração do token, perda de vínculo, Opt-out e releitura da fotografia. [Evidências](adr/0017-memoria-conversacional-do-agente-financiamento.md#evidências-do-incremento-2) |
| 3. Verificação de isolamento e custo | Aprovado em Code Review. BootJAR gerado offline, 42 testes do agente aprovados e consulta regulatória independente verificada. O aceite operacional ainda exige medições de RAM, latência, tamanho do prompt e comportamento no limite da janela com modelos reais. [Evidências](adr/0017-memoria-conversacional-do-agente-financiamento.md#evidências-do-incremento-3) |

A proposta para as páginas **Home**, **Arquitetura**, **Capacidades e contratos**,
**Consulta regulatória** e **Estado e roadmap** da Wiki aguarda autorização de publicação.

---

## AI Evals

O [ADR 0018](adr/0018-ai-evals-reproduziveis.md) foi aceito em Architecture Review. O incremento 1 foi aprovado em Code Review. A validação offline aprovou 95 testes (43 do agente, 19 de configuração MCP e 33 de transporte HTTPS). Os relatórios JUnit confirmaram a exclusão da demonstração real com seletor OpenAI, credencial fictícia e opção de demonstração habilitada no ambiente de CI simulado.

O incremento 2 foi aprovado em Code Review. O build offline do módulo regulatório aprovou 61 testes, incluindo seis cenários fictícios de RAG e cinco verificações de bloqueio antes da primeira solicitação HTTP por orçamento insuficiente. A validação reusou as fixtures de prazos e de MCP stdio. [Evidências do incremento 2](adr/0018-ai-evals-reproduziveis.md#evidências-do-incremento-2)

O incremento 3 e a migração para Responses foram aprovados em Code Review. O aceite técnico abrange o ensaio optativo com Ollama e a contagem e reserva prévia da OpenAI verificadas por HTTP simulado. A Wiki poderá refletir a entrega nas páginas **Arquitetura**, **Capacidades e contratos**, **Consulta regulatória** e **Estado e roadmap** após integração e autorização de publicação.

O primeiro ensaio operacional OpenAI teve aceite parcial. Um pedido fictício em português gerou uma proposta com schema e argumentos válidos, dentro do limite de chamadas e custo. A sessão foi encerrada na confirmação local, com zero chamadas à ferramenta MCP. O roteiro com modelos locais e as demais verificações operacionais do incremento 3 permanecem pendentes. [Resultado OpenAI](adr/0018-ai-evals-reproduziveis.md#retomada-do-ensaio-openai) · [Roteiro e evidências](adr/0018-ai-evals-reproduziveis.md#aceite-operacional)

Em 22/12/2026, uma execução optativa com `gpt-6-luna`, MCP HTTPS real e `GatewayRde` simulado validou a simulação confirmada, a retomada e a equivalência com o pedido completo. O critério de abstenção falhou porque o modelo propôs uma chamada sem taxa informada. A asserção da fixture bloqueou a proposta antes da confirmação e de `tools/call`. Esse bloqueio adicional pertence à fixture de teste. O ensaio foi aprovado em Code Review com o aceite da abstenção pendente. As quatro contagens e quatro gerações consumiram 2.115 tokens de entrada e 270 de saída, com reserva de US$ 0,002312375 e custo estimado de US$ 0,000399375. A latência OpenAI variou de 1.287 a 4.757 ms por caso e a do MCP após confirmação, de 17 a 135 ms. Naquele ensaio, a abstenção com modelo real permaneceu pendente. O limite da janela, o roteiro com Ollama e o ensaio regulatório seguem pendentes. A verificação offline confirmou a exclusão dos ensaios reais da CI mesmo com ambos os opt-ins ativos. [Roteiro e métricas por caso](adr/0018-ai-evals-reproduziveis.md#ensaio-openai-com-mcp-https)

O ensaio focado do finding P2 passou após explicitar as premissas obrigatórias no prompt de pedidos independentes. `gpt-6-luna` gerou uma proposta válida para o pedido completo e se absteve no pedido seguinte, que omitia a taxa. O primeiro caso foi confirmado pela fixture e o segundo terminou sem proposta ou leitura RDE adicional. Duas contagens e duas gerações consumiram 1.187 tokens de entrada e 91 de saída, com custo estimado de US$ 0,000193875. As latências OpenAI foram de 3.487 ms e 1.237 ms. A verificação offline passou em 127 testes e confirmou a exclusão dos ensaios reais na CI simulada. A amostra cobre um pedido por caso. [Ensaio focado e métricas](adr/0018-ai-evals-reproduziveis.md#verificação-focada-da-abstenção-p2)

Os findings P2 de abstenção e seleção foram encerrados. A matriz offline confirmou que `completo` e `abstencao` selecionam exclusivamente seus próprios roteiros, ambos bloqueados antes do transporte com a autorização desativada. O valor legado `1`, o seletor ausente e os cenários com `CI=true` ou `GITHUB_ACTIONS=true` executaram somente casos simulados. As evidências dos ensaios reais foram reutilizadas. O aceite operacional do limite da janela, o roteiro com Ollama e o ensaio regulatório permanecem pendentes. [Matriz offline e encerramento](adr/0018-ai-evals-reproduziveis.md#encerramento-dos-findings-p2)

Em 22/12/2026, na revisão `21a141cfc58f2ab6c7fcbf1c2cb2d2604a104f94`, a tentativa local com Ollama 0.40.25 iniciou com 2.830 MiB livres e foi interrompida durante a inicialização do Gradle após cinco amostras consecutivas com leituras de página. A RAM mínima foi de 2.120 MiB e ocorreram zero inferências. O ensaio de síntese regulatória foi adiado pelo encerramento da sequência, e a busca semântica permanece impedida pela ausência do EmbeddingGemma aprovado. Não houve chamadas OpenAI nem downloads de modelos. O aceite operacional local permanece pendente. [Evidências e impedimentos](adr/0018-ai-evals-reproduziveis.md#retomada-do-aceite-operacional-local)

**Balanço do ADR 0018.** As avaliações automatizadas cobrem o agente e o RAG regulatório com modelos simulados. Os ensaios OpenAI com dados fictícios verificaram simulação confirmada, retomada, equivalência e, em um ensaio focado, abstenção. A política permanente limita chamadas, tokens de entrada e saída e custo antes da execução. O aceite pendente abrange o limite da janela, o roteiro financeiro com Ollama e a validação real da busca semântica e da síntese regulatória. [Resultados e política de custo](adr/0018-ai-evals-reproduziveis.md)

**Integração técnica e publicação do ADR 0018.** A entrega técnica aprovada foi integrada à `main` pelo PR #64 no merge `ed7b0545ba5918f598ce74d18f20226ca7879408`, com **Build e testes** aprovado na CI pós-merge. A publicação no GHCR foi parcial. A API da Signatária concluiu a publicação, enquanto a API do Banco DUP e o Worker da Signatária falharam no `docker push` com `unknown blob`, após aprovação das guardas F01 e F02. A causa no registro permanece indeterminada. A publicação foi recuperada na revisão de merge do ADR 0019. [Recuperação da publicação](continuous-delivery.md#recuperação-da-publicação-no-merge-do-adr-0019) · [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51148577197) · [Diagnóstico e evidências de publicação](continuous-delivery.md#publicação-parcial-após-o-merge-do-adr-0018)

---

## Observabilidade de IA

O [ADR 0019](adr/0019-observabilidade-de-ia.md) foi aceito em revisão arquitetural. O incremento 1 foi aprovado em Code Review e cobre inferência, tokens, custo estimado e bloqueios de orçamento com snapshots OpenMetrics optativos por JVM. O caminho de importação foi validado com Micrometer Prometheus 1.17.4 e Prometheus 3.13.5. O finding P2 foi encerrado após 94 testes focados com modelos simulados. As regressões confirmaram o isolamento das falhas de telemetria e a supressão de snapshots incompletos.

O incremento 2 instrumenta confirmação, cancelamento, abstenção, falhas MCP, recuperação e síntese do RAG. A correlação usa `traceparent` no HTTPS até a leitura RDE e metadados técnicos no stdio. Passaram 199 testes locais offline com modelos simulados e fixtures do ADR 0018. O incremento foi aceito localmente, com os dois findings P2 aprovados em Code Review após cinco regressões focadas. A verificação confirmou a contagem efetiva de evidências regulatórias, o teto de séries e a preservação da consulta diante de falha de telemetria. [Aceite do incremento 2](adr/0019-observabilidade-de-ia.md#aceite-do-incremento-2)

O incremento 3 provisiona o dashboard de IA e registra três capturas locais com dados fictícios e modelos simulados. As 20 expressões PromQL foram validadas nas três TSDBs isoladas com `promtool`, Prometheus e Grafana. A consulta adicional de uso desconhecido foi validada nos replays de inferência. O incremento 3 foi aprovado em Code Review e conclui a entrega técnica do ADR 0019, incluindo a padronização de nomenclatura e o glossário. [Evidências e reprodução](evidencias/observabilidade/README.md) · [Glossário](glossario.md)

**Integração e publicação do ADR 0019.** O [PR #66](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/66) integrou os três incrementos à `main` no merge `fb6d5667f927814267df19685fd3a57ef4a1169d`, com CI pós-merge aprovada. A publicação das três imagens no GHCR foi concluída, recuperando nesta revisão a publicação da API do Banco DUP e do Worker da Signatária. [Registro de Continuous Delivery](continuous-delivery.md#recuperação-da-publicação-no-merge-do-adr-0019)

## Segurança e guardrails de IA

O incremento 1 do ADR 0020 foi aprovado em Code Review, com o P2 encerrado. A CLI valida a consistência dos IUDs por estado e exige custos para resultados calculados, preservando a indeterminação e a ausência justificada de valores. Passaram 103 testes do agente e 38 testes MCP HTTPS offline. [Encerramento do P2](adr/0020-seguranca-e-guardrails-de-ia.md#encerramento-do-p2)

O incremento 2 foi aprovado em Code Review. A confirmação por turno antecede a contagem OpenAI e a confirmação financeira permanece independente. A recusa descarta as premissas retidas. A verificação offline aprovou 111 testes do agente e 38 testes MCP HTTPS. A recusa e o EOF produziram zero requisições no servidor HTTP simulado. [Incremento 2](adr/0020-seguranca-e-guardrails-de-ia.md#incremento-2--envio-externo-e-memória) · [Capturas e reprodução](evidencias/guardrails/README.md)

O incremento 3 foi aprovado em Code Review. A CLI exige digest independente para o catálogo externo, aplica a cobertura temporal e descarta síntese incompatível preservando as evidências regulatórias. A verificação offline aprovou 70 testes do módulo regulatório e três do modo regulatório do agente. [Incremento 3](adr/0020-seguranca-e-guardrails-de-ia.md#incremento-3--catálogo-e-síntese-regulatória) · [Capturas e reprodução](evidencias/guardrails/rag.md)

O incremento 4 foi aprovado em Code Review e conclui tecnicamente o ADR 0020. A validação local aprovou 1.529 testes JUnit e oito casos PromQL. O contador com motivos fixos tem até dez séries na jornada financeira e quatro na regulatória. O check **Build e testes** incorpora a regressão dos motivos, o isolamento de falhas e a consulta PromQL do painel. As evidências incluem os fluxos financeiros do incremento 1 e os motivos consolidados no Grafana. [Incremento 4](adr/0020-seguranca-e-guardrails-de-ia.md#incremento-4--observabilidade-e-consolidação) · [Capturas e reprodução](evidencias/guardrails/consolidacao.md)

**Integração e publicação do ADR 0020.** O [PR #68](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/68) integrou os quatro incrementos à `main` no merge `47e377eae05c033fc787466fd160416b45c8d87b`. A CI pós-merge passou e as três imagens foram publicadas no GHCR. [Registro de integração](adr/0020-seguranca-e-guardrails-de-ia.md#integração-e-publicação) · [Publicação](continuous-delivery.md#publicação-no-merge-do-adr-0020)

## Critérios de conclusão

Esta é a Definition of Done das entregas. Aplique os critérios pertinentes ao risco e ao escopo e registre a evidência na revisão da entrega. Uma divergência documental relevante impede marcar a entrega como concluída.

### Implementação

- O escopo aprovado e os critérios de aceite foram atendidos.
- Os contratos foram preservados ou evoluíram conforme autorização.
- As garantias de domínio e segurança foram preservadas.
- O diff contém somente alterações autorizadas.

### Qualidade de engenharia

- Build e testes relevantes passaram, com cobertura proporcional ao risco.
- Cenários de falha e concorrência foram avaliados quando aplicáveis.
- O Code Review foi concluído e as evidências foram registradas.
- A entrega está livre de regressões conhecidas.

### Documentação e arquitetura

- [ ] A documentação representa o comportamento implementado.
- [ ] Decisões arquiteturais relevantes possuem ADR aprovado.
- [ ] O índice de ADRs está atualizado, quando aplicável.
- [ ] As páginas impactadas da Wiki foram atualizadas ou possuem atualização preparada conforme o fluxo autorizado.
- [ ] Os diagramas existentes continuam corretos.
- [ ] Novos diagramas foram incluídos quando agregam compreensão.
- [ ] O README foi atualizado, quando necessário.
- [ ] O roadmap representa corretamente o estado da entrega.
- [ ] Os contratos e exemplos estão atualizados.
- [ ] As fontes regulatórias utilizadas estão identificadas.
- [ ] As limitações e os trade-offs estão documentados.
- [ ] Não existe divergência conhecida entre código e documentação.

### Governança

- O diff foi integralmente revisado e a baseline Git foi preservada conforme o escopo.
- As autorizações de cada operação foram respeitadas. O commit da entrega foi versionado quando autorizado.
- Limitações e itens não aplicáveis foram registrados com justificativa.
- As evidências distinguem validação local, CI, merge, publicação no GHCR, deployment e publicação documental.
- Atualização de Wiki preparada e aguardando publicação autorizada tem estado explícito, com referência à base e ao conteúdo a publicar.

## Princípios de engenharia

- Preservar fronteiras de domínio claras.
- Introduzir tecnologias somente quando justificadas.
- Evitar overengineering.
- Manter lógica financeira crítica determinística.
- Registrar decisões arquiteturais e trade-offs.
- Distinguir implementação local simulada de capacidades regulatórias reais.
- Evoluir o projeto por entregas funcionais verificáveis.
