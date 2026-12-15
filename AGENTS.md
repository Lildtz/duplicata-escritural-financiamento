# Instruções de engenharia — Duplicata Escritural

## Escopo, autonomia e autorizações

Esta plataforma experimental modela Duplicata Escritural sob a perspectiva do Banco DUP. Leia as instruções aplicáveis e inspecione o código antes de propor ou executar mudanças. Preserve decisões arquiteturais aceitas e justifique mudanças em revisão.

Dentro do escopo solicitado, o agente pode ler e pesquisar, inspecionar Git, implementar, executar as verificações necessárias e corrigir defeitos diretamente relacionados. Confira a branch, o working tree e o índice antes de editar ou versionar. Preserve alterações existentes. Se encontrar alterações inesperadas que interfiram no trabalho, informe a situação e preserve os arquivos e o índice. Evite refatorações laterais, reestruturações e atualização incidental da stack.

Exija autorização específica para cada operação abaixo. Uma autorização vale para a operação e o escopo concedidos.

- Criar commits, fazer push, abrir ou alterar PRs, realizar merge ou rebase. Use Conventional Commits. Antes de gravar, confira o diff e o índice e limite o commit aos arquivos autorizados. Antes de publicar ou integrar, confira branch, alvo, commits, revisão e checks pertinentes.
- Executar `git pull`, force-push, reset, clean, checkout destrutivo ou outra ação que descarte dados ou reescreva histórico. Preserve arquivos locais sem stash, descarte ou substituição indevida.
- Publicar manualmente releases ou imagens, provisionar infraestrutura remota ou executar deployment remoto.
- Publicar alterações na Wiki do GitHub. Preparar uma atualização ou integrar a documentação versionada não concede autorização para publicar na Wiki.
- Alterar a arquitetura, dependências estruturais, módulos, infraestrutura ou configuração fora do escopo concedido. Apresente o problema, as opções e os trade-offs antes de uma alteração arquitetural significativa.

O merge na `main` pode acionar o CI e, após sucesso do CI de push, a publicação automática no GHCR. Deployment remoto exige autorização própria. Registre o estado do CI, da publicação e da implantação separadamente.

## Eficiência operacional e consumo de tokens

- Priorizar soluções simples, prompts concisos e execução proporcional ao risco.
- Reutilizar decisões, ADRs, investigações e evidências existentes.
- Não repetir validações sem alteração relevante ou evidência de necessidade.
- Priorizar testes focados. Utilizar builds completos quando justificados pelo risco.
- Aproveitar a CI como validação completa quando equivalente.
- Acompanhar CI e GHCR automaticamente via CLI ou API, sem exigir confirmação manual do usuário.
- Priorizar mecanismos de espera automatizada, com intervalos de 60 segundos e saída reduzida.
- Evitar polling conduzido pelo modelo, consultas redundantes e leitura integral de logs.
- Em caso de sucesso, informar somente o resultado e as referências das execuções.
- Em caso de falha, investigar somente os jobs e logs relevantes.
- Autorizar a reexecução automática exclusivamente dos jobs que falharam por causas transitórias externas comprovadas, como HTTP 429, HTTP 502/503/504, timeout de rede ou indisponibilidade temporária de serviços.
- Limitar a duas reexecuções adicionais por workflow, com intervalo mínimo de 60 segundos.
- Preservar o SHA e as verificações obrigatórias da execução original.
- Não reexecutar automaticamente falhas de testes, compilação por defeito de código, segurança, vulnerabilidades ou autorização.
- Encerrar as tentativas e reportar o impedimento quando a falha persistir ou sua causa for indeterminada.
- Essa autorização não abrange commits, pushes, merges, publicação manual ou deployments.
- Evitar Computer Use e OCR. Priorizar CLI, APIs e verificações automatizadas. Utilizar Computer Use somente mediante autorização e necessidade técnica demonstrável.
- Utilizar somente as skills pertinentes à atividade.
- Apresentar diffs incrementais e relatórios objetivos, sem reproduzir evidências anteriores.
- Evitar abstrações, dependências, documentação e implementações desnecessárias.
- Considerar consumo de tokens, tempo de execução e intervenção humana na avaliação da eficiência operacional.
- Preservar os critérios de qualidade, segurança, Definition of Done e limites de autorização.

Exceções devem ser justificadas pelo risco ou pela necessidade técnica.

## Segurança, credenciais e proteção de dados

- Mantenha credenciais fora do código, do Git, dos artefatos e das saídas de diagnóstico. Isso inclui tokens, senhas, chaves de API, certificados privados e arquivos `.env`. Use configuração externa por ambiente. Exemplos versionados, como `.env.example`, devem conter apenas valores fictícios ou espaços para preenchimento.
- Preserve identidades distintas para Sacador e Financiador. A autenticação Bearer da integração é exclusiva do ambiente local simulado. Preserve o provisionamento do Financiador e a validação da identidade e do papel. Dados recebidos do cliente, inclusive CNPJ e identificadores em headers, não substituem a identidade autenticada.
- Na Signatária, a consulta exige o Financiador beneficiário e uma autorização **ATIVA e vigente**, revalidada no banco a cada página. Revogação confirmada ou expiração bloqueia novas consultas. Isole por Sacador e pelo **CNPJ completo**, inclusive nas consultas a projeções. CNPJ raiz pode fazer parte de um cenário futuro de Base de Controle, sem substituir esse isolamento. Preserve o contrato de acesso a recursos alheios e evite revelar sua existência.
- Proteja dados financeiros, pessoais e credenciais em logs, métricas, traces, erros e fixtures. Use dados fictícios e credenciais de teste no ambiente local. Prefira contexto operacional suficiente para diagnóstico e etiquetas de baixa cardinalidade. Mantenha restritos os endpoints administrativos e de monitoramento conforme seus perfis.
- Preserve a separação entre simulação e ambiente real. A Signatária é B3-like porque usa contratos públicos como referência. Diferencie regra oficial, simplificação do projeto e hipótese arquitetural. Valide alegações e contratos regulatórios nas fontes públicas oficiais. Evite inferir APIs, campos, regras ou topologia de mercado e nunca presuma acesso a ambientes reais da B3 ou de outros participantes.

## Fronteiras arquiteturais e fontes de verdade

### Aderência aos contratos externos

- Use a B3 como referência prioritária para os contratos externos da Signatária simulada. Preserve, no subconjunto implementado, os papéis, métodos HTTP, rotas, parâmetros, payloads, identificadores, estados, erros e a semântica síncrona ou assíncrona documentados. O contrato da infraestrutura prevalece sobre preferências técnicas do projeto.
- Registre a fonte oficial, a versão, a data, a seção e o schema verificado quando disponível. Distinga o que foi confirmado por schema, documentado em manual, interpretado, assumido no simulador ou deixado fora do escopo. Identifique as lacunas e limite as alegações de compatibilidade à evidência obtida.
- Preserve os contratos existentes durante a migração e identifique as operações próprias do simulador. Valide os contratos novos no transporte, incluindo cenários de sucesso, rejeições, autorização e transições observáveis.
- Mantenha os modelos e as decisões financeiras do Banco DUP independentes dos DTOs de integração. Simplifique a implementação interna da Signatária desde que o comportamento externo do subconjunto adotado seja preservado.
- Trate a Núclea e outras infraestruturas como integrações potencialmente distintas da B3. Verifique seus contratos, endpoints, campos e comportamentos. Introduza outro adapter somente para um caso de uso aprovado.

### Banco DUP e Signatária

As integrações implementadas seguem estes fluxos:

```text
Banco DUP → GatewayRegistradora → GatewayRegistradoraHttp (RestClient) → Signatária
Banco DUP → GatewayRde → GatewayRdeHttp (RestClient) → Signatária
```

- O Banco DUP responde por elegibilidade e futuras políticas, propostas e operações de crédito, clientes, limites, precificação, exposição e decisões de financiamento. A Signatária responde pela escrituração e pela autorização e consulta simuladas. Ela mantém os dados que estão sob sua responsabilidade e aplica as regras da consulta antes de disponibilizar duplicatas.
- Banco DUP e Signatária têm autonomia tecnológica e operacional. Comunique as instituições exclusivamente por contratos externos aprovados. A RDE do projeto usa REST/HTTPS como fronteira prevista, preservando o contrato HTTP legado. Kafka é exclusivamente interno a cada instituição. É proibido compartilhar clusters, tópicos, bancos de dados, Outbox, Inbox ou bibliotecas de domínio entre elas. [ADR 0005](docs/adr/0005-independencia-institucional-e-mensageria-interna.md)
- O Banco DUP opera com modelos próprios. `GatewayRegistradora` preserva os contratos legados de solicitar autorização, consultar autorização e consultar duplicatas. `GatewayRde` representa as operações do Financiador no subconjunto RDE local, conforme o ADR 0009. Integrar uma única Signatária contratada é a simplificação adotada para a primeira versão no ADR 0003. A decisão preserva a possibilidade de outras integrações de negócio justificadas.
- Interoperabilidade, roteamento, descoberta de Signatárias e localização de Sacadores, Duplicatas ou Agendas ficam fora do Banco DUP. É proibido acessar diretamente a Base de Controle, o Ambiente de Interoperabilidade ou participantes externos para executar essas responsabilidades, inclusive como contorno de indisponibilidade. Se a integração interoperável for implementada, a Signatária tratará essas falhas e acessará o Ambiente de Interoperabilidade por uma fronteira própria, como a porta conceitual `GatewayInteroperabilidade`.
- A Signatária é um executável com capacidades distintas de Escrituração e Registro, conforme o ADR 0003. Escrituração detém `Duplicata`, seu repositório e os dados imutáveis da emissão. O módulo `consultarecebiveis` mantém a autorização legada local e pede a projeção paginada à aplicação de Escrituração, sem acessar diretamente seu repositório. Registro simulado inclui Opt-in, Opt-out e Agenda Online.
- Cada bounded context mantém sua fonte de verdade. Entre aplicações, use identificadores de negócio e contratos de integração. São vedados compartilhamento de bancos, tabelas, entidades JPA e outros modelos persistentes, bem como chaves estrangeiras entre bancos de contextos diferentes.
- Preserve a autorização pelo Opt-in original na transação PostgreSQL da consulta ou materialização, com revalidação e coordenação por locks com Opt-out. Projeções assíncronas não substituem a decisão autoritativa. Evolua primeiro por papéis de API e Worker do mesmo artefato após o piloto Kafka. Extraia executáveis ou serviços apenas com justificativa e revisão própria. [Agenda Online](docs/agenda-online.md#autorização-e-concorrência) · [ADR 0007](docs/adr/0007-topologia-operacional-api-worker.md)

### Sacador local, referências externas e intermediação

- Modele um `Sacador` local apenas se ele contratou a Signatária simulada para escriturar suas duplicatas. Os cadastros, duplicatas, processamentos e a Agenda local pertencem às capacidades responsáveis. Para um Sacador externo, consulte pela futura interoperabilidade e mantenha, quando necessário, apenas referências e estado técnico transitório da operação. Preserve dados e autoridade sobre Duplicatas e Agenda no contexto de origem.
- A futura Interoperabilidade representa a Base de Controle e os mecanismos de troca entre Signatárias. Mantém vínculos e informações de localização e roteamento, sem centralizar o cadastro ou assumir autoridade sobre ativos, agendas ou crédito. Crie o serviço independente apenas quando um caso de uso justificar essa fronteira. Represente outros participantes com identificadores genéricos, como `SIGNATARIA_EXTERNA_001`, e fixtures ou respostas simuladas identificadas como tais.
- Agente Financiador e Intermediador são papéis distintos. O Banco DUP só poderá atuar como Intermediador mediante autorização apropriada do Sacador. O Sacador permanece representado e seu Escriturador responsável permanece o mesmo. Modele autorização, escopo, vigência e revogação separadamente quando o caso de uso existir. Evite tratar o Intermediador como atributo permanente do Sacador.

## Linguagem ubíqua e responsabilidades de domínio

- **Duplicata** é a duplicata escritural consultada e avaliada.
- **Recebível** é o conceito mais amplo.
- **Operação de crédito** é o financiamento formalizado pelo Banco DUP.
- **Título** é reservado ao contexto de operações ou instrumentos de crédito. No Banco DUP, não o use como sinônimo genérico de Duplicata.

Use **Escriturador** para o papel de escrituração, **Registradora** para o de registro e **Signatária** para a infraestrutura que pode acumular papéis conforme o contexto. A organização física das aplicações é uma decisão de engenharia. Consulte os ADRs e suas referências oficiais ao tratar de papéis ou contratos de mercado.

Regras financeiras críticas pertencem a **Java determinístico**. Inclua nesse limite elegibilidade, cálculos, limites, precificação, concentração, risco calculável, validações, transições de estado, consistência, idempotência e persistência. Agentes de IA e LLMs podem interpretar, planejar, selecionar ferramentas, investigar e explicar ou recomendar resultados. Preserve no código a decisão efetiva e as invariantes, inclusive quando uma futura ferramenta MCP oferecer acesso ao caso de uso.

A elegibilidade da 5.1 é experimental. Valor nominal não equivale a saldo disponível. A avaliação não verifica liquidação, ônus ou disponibilidade jurídica nem constitui aprovação de crédito. [Elegibilidade de duplicatas](docs/elegibilidade-duplicatas.md)

<a name="4-estado-atual-e-arquitetura-planejada"></a>

## Estado implementado e capacidades futuras

- O monorepo Gradle tem dois subprojetos Spring Boot, `duplicata-escritural-financiamento-api` e `duplicata-escritural-signataria-api`. O nome lógico da raiz é `duplicata-escritural-plataforma`; o diretório do repositório permanece `duplicata-escritural-financiamento`. Após renomeação deliberada, reimporte o Gradle no IntelliJ. Metadados gerados em `.idea/` ficam fora do versionamento.
- O Banco DUP tem integração HTTP legada síncrona com a Signatária para autorização e consulta paginada. A Entrega 5.1 está integrada à `main`. `MotorElegibilidade` verifica valor nominal positivo e representável em centavos e vencimento posterior à data comercial. `ServicoElegibilidade` reutiliza a consulta autorizada e avalia uma página por chamada, preservando ordem, metadados e falhas tipadas. Os beans Spring do perfil `local` usam relógio UTC injetável e uma data comercial por página em `America/Sao_Paulo`. A avaliação é interna e transitória, sem endpoint próprio ou persistência. Preserve os resultados, motivos e a precedência documentados.
- A Signatária tem PostgreSQL/JPA/Flyway, Sacador local, CNPJ numérico e alfanumérico, recebimento durável e consulta de Escrituração Manual, idempotência transacional e processamento assíncrono que cria a Duplicata local com IUD simulado. Os agendadores exigem habilitação explícita. A consulta legada é paginada, sem snapshot entre páginas. Opt-in, Opt-out e Agenda Online materializada estão integrados no perfil `local`. A avaliação de disponibilidade é interna.
- A Signatária expõe no perfil `local` as consultas de Carteira e de Duplicata por IUD. Os totais nominais e financeiros usam somente a fotografia da Agenda e preservam o Opt-in original. [Consultas de Carteira](docs/agenda-online.md#consultas-de-carteira) · [ADR 0009](docs/adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md)
- A 5.4.7 disponibiliza no Banco DUP o adapter RDE no perfil `local`, ao lado do legado. Cada chamada consome uma operação de Opt-in, Opt-out, Agenda ou Carteira da Signatária contratada. A 5.4.8 compõe a jornada em serviço interno e transitório, com submissão separada da retomada por leitura, correlação de referências e limites de polling e paginação. Preserve a origem configurada, os recibos assíncronos, as falhas tipadas e a semântica da fotografia financeira. Comandos com resultado indeterminado seguem sem reenvio automático. [Jornada RDE](docs/adapter-rde-banco-dup.md#jornada-do-financiador)
- Preserve a identidade legada de persistência quando tecnicamente necessária. A renomeação de `duplicata-escritural-escrituradora-api` para `duplicata-escritural-signataria-api` preservou banco e schema `escrituradora`, variáveis `ESCRITURADORA_DB_*`, serviço `postgres-escrituradora`, volume `postgres-escrituradora-data`, configuração de conexão e Flyway/JPA e porta HTTP 8081. Renomear aplicação ou package não justifica renomear a infraestrutura ou migrar dados.
- As aplicações têm Actuator e observabilidade com logs estruturados, métricas e tracing. O CI obrigatório, o empacotamento Docker e a publicação no GHCR estão implementados. O deployment remoto da 4.5.3 foi postergado para o final do projeto, sem contratação de infraestrutura.
- A Escrituração da Signatária dispõe de piloto Kafka interno, optativo no perfil local em uma única JVM. A Outbox é transacional e a varredura PostgreSQL permanece responsável pela recuperação. [ADR 0006](docs/adr/0006-publicacao-duravel-e-idempotencia.md)
- Interoperabilidade, Registro regulatório real, papéis operacionais separados de API e Worker, Spring AI, MCP, agentes de IA e RAG são capacidades futuras. Kafka é exclusivamente interno a cada instituição. Banco DUP e Signatária mantêm clusters, tópicos, persistência, Outbox, Inbox e modelos internos de domínio independentes. Simulação, seleção de carteira, precificação e contratação evoluirão conforme casos de uso concretos. Use o [roadmap](docs/roadmap.md) e a [arquitetura](docs/arquitetura.md) para distinguir o que está implementado, planejado ou condicionado.

## Princípios de engenharia e convenções Java

- Aplique YAGNI. Parta do problema e da responsabilidade para identificar fronteira, solução e tecnologia. Reaproveite comportamento do projeto, Java e Spring antes de introduzir biblioteca, framework ou infraestrutura. Justifique necessidade, compatibilidade e custo de manutenção de dependências novas. Mantenha mudanças de versão deliberadas.
- Organize a aplicação por capacidade de negócio. Mantenha no mesmo processo capacidades que compartilham invariantes, transações, ownership ou ciclo de vida. Um serviço independente precisa de uma justificativa concreta, como fronteira externa, deploy e escala próprios ou isolamento operacional. A Signatária simula uma fronteira externa ao Banco DUP. A elegibilidade pertence ao Banco DUP.
- Aplique DDD para expressar invariantes, responsabilidade e linguagem. Use agregados e entidades com comportamento quando protegerem consistência. Organize adapters, controllers e repositórios junto à capacidade que atendem.
- Use arquitetura hexagonal quando uma porta representar contrato ou fronteira real, desacoplamento significativo ou substituição necessária. Adapters concentram detalhe de transporte e persistência e mapeiam modelos explícitos. `GatewayRegistradora` e `GatewayRde` representam os contratos do Banco DUP com a Signatária. `GatewayInteroperabilidade` é conceitual. Preserve `GatewayEscrituradora` em exemplos históricos e avalie sua responsabilidade antes de alterar usos existentes.
- Escreva Java claro e explícito, com nomes precisos, unidades coesas, baixo acoplamento, composição, imutabilidade quando apropriada e APIs simples. Evite herança artificial, parâmetros booleanos ambíguos, classes utilitárias genéricas e abstrações especulativas. Considere chamadores e dados existentes antes de mudar contratos.
- Nomeie capacidades e conceitos de negócio preferencialmente em português. Termos técnicos consolidados, como REST, Gateway, Adapter e Outbox, podem manter seu nome. Para aplicações, use `duplicata-escritural-{capacidade}` ou `duplicata-escritural-{capacidade}-{tipo}` quando o tipo ajudar a expressar a responsabilidade.
- Preserve Java 21, Spring Boot 4.1.x, Gradle 9.8, Kotlin DSL e JUnit como baseline. Use o Gradle Wrapper versionado. Consulte os arquivos de build para as versões exatas e isole atualizações estruturais em mudanças deliberadas. Modele ferramentas MCP para capacidades úteis aos agentes quando houver caso de uso, sem espelhar endpoints REST.

## Persistência, integrações, resiliência e observabilidade

### Persistência, transações e eventos

- Evolua o schema PostgreSQL por migrations versionadas com Flyway. Preserve integridade de dados e compatibilidade com registros existentes. Use validação de schema e mantenha evolução automática fora dos ambientes relevantes. Modele constraints, unicidade e índices para proteger invariantes e atender padrões de acesso comprovados.
- Priorize Spring Data JPA como mecanismo padrão de persistência.
- Prefira Derived Queries, JPQL, projeções e recursos de locking do JPA sempre que atenderem às garantias requeridas.
- Utilize SQL nativo quando houver justificativa técnica concreta, preferencialmente por meio do Spring Data JPA.
- Utilize JDBC ou JdbcClient somente quando oferecer vantagem técnica demonstrável em relação às alternativas anteriores.
- Não substitua operações convencionais de JPA por SQL nativo ou JDBC por mera conveniência.
- Justifique essas exceções durante Implementation Strategy, Architecture Review e Code Review.
- Preserve as garantias transacionais, de integridade, desempenho e concorrência acima da preferência tecnológica.
- Para operações financeiras e mudanças de estado, avalie reenvio, timeout após processamento, duplicidade, redelivery e disputa entre requisições. Diferencie a idempotência da requisição HTTP da idempotência do processamento. Quando exigida, documente a chave, quem a gera, o escopo, o tempo de retenção e o comportamento para repetição e concorrência.
- Proteja invariantes concorrentes na fronteira compartilhada entre instâncias. Escolha constraint, operação atômica, locking ou isolamento transacional conforme a disputa e a consistência exigida. Uma trava apenas em memória não protege múltiplas instâncias. Considere falha parcial e recuperação antes de escolher a estratégia.
- Introduza Kafka apenas para uma necessidade concreta de integração, processamento assíncrono ou múltiplos consumidores. Avalie semântica de entrega, inclusive at-least-once, duplicidade e consumidor idempotente, ordenação, retries, DLQ, grupos, evolução de schema e observabilidade. Evite pressupor exactly-once ponta a ponta.
- Quando uma operação precisar persistir estado e publicar evento de forma consistente, evite dual write ingênuo e avalie Transactional Outbox. A necessidade de consistência entre persistência e evento orienta a decisão.

### APIs e dependências externas

- Preserve contratos explícitos com validação na entrada, status HTTP adequados, erros previsíveis e compatibilidade ou versionamento deliberado. Controllers coordenam transporte. Regras de negócio ficam no domínio ou na aplicação. Mantenha DTOs de transporte e modelos persistentes fora das fronteiras de domínio e dos contratos que não lhes pertencem.
- No Banco DUP, preserve os timeouts de conexão e leitura da Signatária e as falhas tipadas para HTTP, transporte, timeout ou resposta incompatível. O adapter reutiliza o contrato local autenticado e o serviço propaga falhas ao chamador. Indisponibilidade ou autorização recusada não pode ser interpretada como página vazia ou como resultado de avaliação.
- Considere timeout, indisponibilidade, rate limit, correlação e observabilidade como requisitos de uma fronteira distribuída. Na integração atual, cache, retry automático da aplicação e circuit breaker ficam fora do fluxo. Só acrescente um desses mecanismos se houver necessidade concreta e comportamento seguro. Antes de retry, avalie idempotência, timeout após processamento, elegibilidade a retry, limites e backoff.

### Observabilidade

- Preserve health checks, logs estruturados, métricas, tracing e correlação entre aplicações. Em mudanças de integração e processamento, mantenha sinais úteis para distinguir rejeição de negócio, indisponibilidade técnica e falha inesperada.
- Use níveis, campos e cardinalidade adequados. Identifique operação e resultado em vez de registrar payloads ou credenciais. Ao alterar métricas, considere os consumidores e indicadores existentes. Consulte o guia para nomes, profiles, coleta, painéis e testes PromQL. [Observabilidade](docs/observabilidade.md)

## Governança documental

A documentação faz parte da entrega. Avalie o impacto documental desde a delimitação do escopo. Consulte os ADRs aplicáveis, formalize decisões arquiteturais relevantes com aprovação e preserve o histórico ao complementar ou suceder registros. Atualize o índice de ADRs quando aplicável.

Antes de solicitar commit, PR ou merge, confira a [Definition of Done](docs/roadmap.md#critérios-de-conclusão) e a correspondência entre código, README, roadmap, diagramas, contratos, exemplos e fontes oficiais afetados. Identifique o que está implementado, aprovado, proposto, planejado ou condicionado. Use o README como entrada do portfólio, a Wiki como navegação para negócio, produto, gestão e engenharia, e `docs/` como referência técnica versionada. Mantenha documentação predominantemente em português e preserve a terminologia técnica consolidada. Prefira links e diagramas que melhorem a compreensão e evite duplicar explicações.

Identifique as páginas da Wiki afetadas e registre o estado de sua atualização. A Wiki deve apontar para a documentação e os ADRs versionados e refletir a `main` publicada. A necessidade de atualizar um documento não autoriza a edição ou a publicação fora do escopo concedido.

No domínio regulado, identifique a origem, a versão ou data e as seções aplicáveis das fontes públicas e oficiais utilizadas. Diferencie exigências regulatórias, contratos públicos, hipóteses locais, comportamentos simulados e decisões internas de arquitetura. Use informações públicas e atribua a instituições reais apenas características internas comprovadas publicamente. Mantenha informações proprietárias ou confidenciais fora da documentação.

## Processo de implementação, testes e Code Review

1. **Entenda o trabalho.** Leia o escopo, as instruções aplicáveis, o código, os contratos e as decisões afetadas. Identifique o comportamento esperado, os chamadores e os riscos. Para mudanças não triviais, avalie alternativas e adote a menor solução suficiente. Registre a estratégia na medida necessária para a mudança.
2. **Revise a arquitetura quando pertinente.** Em alterações significativas, exponha problema, alternativas, decisão, trade-offs e consequências antes de alterar a arquitetura. Confira se o Banco DUP permanece fora de roteamento e interoperabilidade, se ativos externos não são assumidos como dados locais e se Escrituração e Registro continuam capacidades distintas. Resolva conflitos entre decisões, contrato e implementação antes de codificar. Preserve o contexto histórico dos ADRs.
3. **Implemente dentro do escopo.** Preserve contratos, comportamento dos chamadores e dados existentes conforme o escopo. Trate incompatibilidades e falhas concorrentes quando pertinentes.
4. **Verifique conforme o risco.** Use testes unitários para regras determinísticas, integração para contratos e fronteiras reais e Testcontainers quando a infraestrutura influenciar o resultado. Exercite o comportamento significativo, inclusive falhas relevantes, com fixtures existentes quando servirem ao caso. Evite mocks ou testes que só reproduzam detalhes internos.
5. **Revise o diff e a entrega.** Confira arquivos rastreados, novos e índice quando houver staging. Execute `git diff --check` e, antes de commit, `git diff --cached --check`. Verifique regressões, contratos, dependências, segurança, avisos relevantes, segredos e artefatos gerados. Mantenha `.gradle/`, `build/`, `out/`, `.idea/`, `*.class` e saídas locais fora do Git. Preserve os scripts, JAR e propriedades do Wrapper. Ao implementar uma decisão arquitetural relevante, revise e atualize os ADRs e diagramas afetados, preservando o histórico e identificando o estado implementado.
6. **Registre a evidência.** Informe comandos, resultados e verificações que ficaram pendentes. Use quantidades de testes extraídas dos relatórios quando necessárias. Diferencie revisão local, CI aprovado, merge e validação operacional. Antes de integrar, confira a aprovação de Code Review e o check obrigatório **Build e testes** da revisão candidata no GitHub Actions. Execute as operações Git autorizadas separadamente conforme o escopo concedido.

### Seleção das verificações

- Para mudança de comportamento, compile o módulo afetado e execute os testes relevantes. Amplie a verificação quando houver impacto entre módulos, mudança de infraestrutura, dependência estrutural ou exigência de aceite. Para o build completo local, use `./gradlew clean build` ou `.\gradlew.bat clean build` no Windows, com o Wrapper do repositório.
- Mudanças só de texto pedem revisão de links, consistência, formatação e diff. Aplique validações de configuração ou ferramentas específicas quando o artefato alterado exigir. Reaproveite evidência equivalente do mesmo código quando pertinente, sem substituir CI obrigatório nem apresentar como executado um teste que não rodou.
- O CI de PR para a `main` e de push na `main` executa o build completo e testes PromQL no check **Build e testes**. Use o procedimento documentado para validar regras PromQL e indicadores quando alterados ou quando for critério explícito de aceite. Reporte falhas e limitações de ambiente e identifique o que ainda precisa de confirmação.


## Skills, Ponytail e referências documentais

| Skill | Quando usar |
|---|---|
| [implementation-strategy](.agents/skills/implementation-strategy/SKILL.md) | Antes de implementar mudança não trivial, para delimitar comportamento, escopo, riscos e a menor solução suficiente. |
| [architecture-review](.agents/skills/architecture-review/SKILL.md) | Antes de mudanças materiais de fronteira, contrato arquitetural, dependência estrutural ou operação. Reaproveite a análise inicial e aprofunde os trade-offs pertinentes. |
| [code-change-verification](.agents/skills/code-change-verification/SKILL.md) | Depois de mudanças relevantes, para selecionar evidências de verificação, revisar o diff e conferir escopo, segurança e regressões. |

Use Ponytail quando disponível e pertinente para questionar complexidade, reaproveitar soluções simples e revisar abstrações, dependências ou serviços desnecessários. Preserve correção, segurança, cobertura, legibilidade e decisões arquiteturais. Aproveite a revisão já feita durante implementação ou diff quando ela responder às mesmas perguntas. As obrigações deste arquivo continuam válidas quando uma skill ou plugin estiver indisponível.

Consulte as fontes conforme a mudança. Preserve os ADRs históricos e confirme o estado atual no código, na configuração e no roadmap.

| Informação | Referência |
|---|---|
| Objetivos, visão e execução do projeto | [README](README.md) e [ambiente local](infra/local/README.md) |
| Entregas implementadas, planejamento, aprovações e evidências | [Roadmap](docs/roadmap.md) |
| Fronteiras, evolução e decisões de arquitetura | [Visões e diagramas](docs/arquitetura.md) e [índice dos ADRs](docs/adr/README.md) |
| Escrituração e processamento local | [Escrituração Manual](docs/escrituracao-manual.md) e [processamento assíncrono](docs/processamento-assincrono-escrituracao.md) |
| Contratos, perfis, provisionamento e elegibilidade | [Autorização e consulta](docs/autorizacao-consulta.md) e [elegibilidade de duplicatas](docs/elegibilidade-duplicatas.md) |
| Telemetria, CI e publicação de imagens | [Observabilidade](docs/observabilidade.md), [workflow de CI](.github/workflows/ci.yml) e [guia de Continuous Delivery](docs/continuous-delivery.md) |
