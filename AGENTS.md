# Instruções de engenharia — Duplicata Escritural

## Escopo, autonomia e autorizações

Esta plataforma experimental modela Duplicata Escritural sob a perspectiva do Banco DUP. Leia as instruções e o código antes de propor ou executar mudanças. No escopo solicitado, pesquise, inspecione o Git, implemente, verifique e corrija defeitos relacionados. Confira branch, working tree e índice antes de editar ou versionar. Preserve arquivos, índice e alterações existentes e informe mudanças inesperadas que interfiram no trabalho. Evite refatorações laterais, reestruturações e atualizações incidentais da stack. Preserve decisões arquiteturais aceitas e justifique mudanças em revisão.

Exija autorização específica para cada operação abaixo. Uma autorização vale para a operação e o escopo concedidos.

- Criar commits, fazer push, abrir ou alterar PRs, realizar merge ou rebase. Use Conventional Commits. Antes do commit, confira diff e índice e inclua só arquivos autorizados. Antes de publicar ou integrar, confira branch, alvo, commits, revisão e checks.
- Executar `git pull`, force-push, reset, clean, checkout destrutivo ou outra ação que descarte dados ou reescreva histórico. Preserve arquivos locais sem stash, descarte ou substituição indevida.
- Reexecutar jobs de CI ou de publicação no GHCR.
- Publicar manualmente releases ou imagens, provisionar infraestrutura remota ou executar deployment remoto.
- Publicar alterações na Wiki do GitHub. Preparar uma atualização ou integrar a documentação versionada não concede autorização para publicar na Wiki.
- Alterar a arquitetura, dependências estruturais, módulos, infraestrutura ou configuração fora do escopo concedido. Apresente o problema, as opções e os trade-offs antes de uma alteração arquitetural significativa.

O merge na `main` pode acionar a CI e, após sucesso da CI de push, a publicação automática no GHCR. Registre CI, publicação e deployment remoto separadamente. O deployment exige autorização própria.

## Eficiência operacional e consumo de tokens

- Use soluções simples, prompts concisos e validação proporcional. Reuse decisões e investigações. Repita verificações só após mudança relevante ou necessidade comprovada. Prefira testes focados e CI equivalente. Justifique builds completos pelo risco. Ao concluir incremento relevante, prefira nova sessão ou compacte o contexto. Retome pelo AGENTS.md, ADRs, roadmap e histórico Git.
- O mantenedor acompanha manualmente a CI e a publicação no GHCR. Após abrir um PR ou realizar um merge autorizado, informe o SHA completo da revisão do PR ou do merge e os links pertinentes disponíveis. Encerre a execução sem polling, espera ou acompanhamento automático.
- Aceite a confirmação do mantenedor para o SHA correspondente como evidência operacional do resultado. Preserve internamente a origem dessa confirmação, sem reproduzir narrativas sobre a interação na documentação pública ou nos PRs, salvo quando relevante para auditoria ou rastreabilidade. Faça consultas pontuais, investigações de falhas e verificações complementares somente quando solicitado. Em uma investigação, examine apenas os jobs e logs relevantes.
- Reexecute jobs somente com autorização específica e falha externa transitória comprovada (HTTP 429/502/503/504, timeout de rede ou indisponibilidade temporária). Limite a duas reexecuções por workflow, com intervalo mínimo de 60 s, mesmo SHA e checks obrigatórios. Exclua falhas de testes, compilação por defeito, segurança, vulnerabilidades ou autorização. Se a falha persistir ou a causa for incerta, encerre e reporte.
- Quando solicitada a verificação da publicação, confira no GHCR os digests e a revisão, execução e tentativa de CI autorizadas de cada imagem. Confirme o par API/Worker da Signatária conforme os ADRs 0007 e 0011.
- Prefira CLI, APIs e automação. Evite OCR. Use Computer Use apenas com autorização e necessidade técnica demonstrável. Use skills pertinentes.
- Apresente diffs incrementais e relatórios objetivos. Referencie evidências prévias. Evite abstrações, dependências, documentação e código desnecessários. Avalie tokens, tempo e intervenção humana, preservando qualidade, segurança, Definition of Done e autorizações.

Exceções devem ser justificadas pelo risco ou pela necessidade técnica.

## Segurança, credenciais e proteção de dados

- Mantenha credenciais fora do código, do Git, dos artefatos e das saídas de diagnóstico. Isso inclui tokens, senhas, chaves de API, certificados privados e arquivos `.env`. Use configuração externa por ambiente. Exemplos versionados, como `.env.example`, devem conter apenas valores fictícios ou espaços para preenchimento.
- Preserve identidades distintas para Sacador e Financiador. A autenticação Bearer da integração é exclusiva do ambiente local simulado. Preserve o provisionamento do Financiador e a validação da identidade e do papel. Dados recebidos do cliente, inclusive CNPJ e identificadores em headers, não substituem a identidade autenticada.
- Na Signatária, a consulta exige o Financiador beneficiário e uma autorização **ATIVA e vigente**, revalidada no banco a cada página. Revogação confirmada ou expiração bloqueia novas consultas. Isole por Sacador e pelo **CNPJ completo**, inclusive nas consultas a projeções. CNPJ raiz pode fazer parte de um cenário futuro de Base de Controle, sem substituir esse isolamento. Preserve o contrato de acesso a recursos alheios e evite revelar sua existência.
- Proteja dados financeiros, pessoais e credenciais em logs, métricas, traces, erros e fixtures. Use dados fictícios e credenciais de teste no ambiente local. Prefira contexto operacional suficiente para diagnóstico e etiquetas de baixa cardinalidade. Mantenha restritos os endpoints administrativos e de monitoramento conforme seus perfis.
- Preserve a separação entre simulação e ambiente real. A Signatária é B3-like porque usa contratos públicos como referência. Diferencie regra oficial, simplificação do projeto e hipótese arquitetural. Valide alegações e contratos regulatórios nas fontes públicas oficiais. Evite inferir APIs, campos, regras ou topologia de mercado e nunca presuma acesso a ambientes reais da B3 ou de outros participantes.

### Minimização de custos com APIs de IA

- Use modelos simulados nas verificações determinísticas e priorize Ollama local nos ensaios com modelos reais. Mantenha a CI independente de provedores reais, inclusive quando o ambiente contiver credenciais ou opções de demonstração.
- Use OpenAI somente mediante autorização explícita para o experimento e exclusivamente com dados fictícios. Selecione o modelo mais econômico que satisfaça os critérios de aceite.
- Adote US$ 0,05 como teto padrão por ensaio faturável autorizado. Antes de executar, dimensione chamadas e tokens de entrada e saída pela cobertura necessária, estime a reserva total e encerre antes de uma chamada que possa exceder o saldo. Reutilize evidências compatíveis e evite chamadas redundantes.
- Proíba fallback automático para provedores faturáveis. Mantenha credenciais exclusivamente em configuração externa, fora do código, Git, datasets, logs e relatórios. [ADR 0018](docs/adr/0018-ai-evals-reproduziveis.md)

## Fronteiras arquiteturais e fontes de verdade

### Aderência aos contratos externos

- Use a B3 como referência prioritária para os contratos externos da Signatária simulada. Preserve, no subconjunto implementado, os papéis, métodos HTTP, rotas, parâmetros, payloads, identificadores, estados, erros e a semântica síncrona ou assíncrona documentados. O contrato da infraestrutura prevalece sobre preferências técnicas do projeto.
- Registre a fonte oficial, a versão, a data, a seção e o schema verificado quando disponível. Distinga o que foi confirmado por schema, documentado em manual, interpretado, assumido no simulador ou deixado fora do escopo. Identifique as lacunas e limite as alegações de compatibilidade à evidência obtida.
- Preserve os contratos existentes durante a migração e identifique as operações próprias do simulador. Valide os contratos novos no transporte, incluindo cenários de sucesso, rejeições, autorização e transições observáveis.
- Mantenha os modelos e as decisões financeiras do Banco DUP independentes dos DTOs de integração. Simplifique a implementação interna da Signatária desde que o comportamento externo do subconjunto adotado seja preservado.
- Trate a Núclea e outras infraestruturas como integrações potencialmente distintas da B3. Verifique seus contratos, endpoints, campos e comportamentos. Introduza outro adapter somente para um caso de uso aprovado.

### Banco DUP e Signatária

```text
Banco DUP → GatewayRegistradora → GatewayRegistradoraHttp (RestClient) → Signatária
Banco DUP → GatewayRde → GatewayRdeHttp (RestClient) → Signatária
```

- O Banco DUP responde por elegibilidade e futuras políticas, propostas e operações de crédito, clientes, limites, precificação, exposição e decisões de financiamento. A Signatária responde por seus dados de escrituração, autorização e consulta simuladas e aplica as regras de consulta antes de disponibilizar duplicatas.
- Banco DUP e Signatária têm autonomia tecnológica e operacional. Comunique as instituições exclusivamente por contratos externos aprovados. A RDE do projeto usa REST/HTTPS como fronteira prevista, preservando o contrato HTTP legado. Kafka é exclusivamente interno a cada instituição. É proibido compartilhar clusters, tópicos, bancos de dados, Outbox, Inbox ou bibliotecas de domínio entre elas. [ADR 0005](docs/adr/0005-independencia-institucional-e-mensageria-interna.md)
- O Banco DUP usa modelos próprios. `GatewayRegistradora` preserva a solicitação e consulta de autorização e a consulta de duplicatas. `GatewayRde` representa o Financiador no subconjunto RDE local. A primeira versão integra uma única Signatária contratada e admite outras integrações de negócio justificadas. [ADR 0003](docs/adr/0003-consolidacao-papeis-signataria.md) · [ADR 0009](docs/adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md)
- Interoperabilidade, roteamento, descoberta de Signatárias e localização de Sacadores, Duplicatas ou Agendas ficam fora do Banco DUP. É proibido acessar diretamente a Base de Controle, o Ambiente de Interoperabilidade ou participantes externos para executar essas responsabilidades, inclusive como contorno de indisponibilidade. Se a integração interoperável for implementada, a Signatária tratará essas falhas e acessará o Ambiente de Interoperabilidade por uma fronteira própria, como a porta conceitual `GatewayInteroperabilidade`.
- A Signatária é um executável com capacidades distintas de Escrituração e Registro, conforme o ADR 0003. Escrituração detém `Duplicata`, seu repositório e os dados imutáveis da emissão. O módulo `consultarecebiveis` mantém a autorização legada local e pede a projeção paginada à aplicação de Escrituração, sem acessar diretamente seu repositório. Registro simulado inclui Opt-in, Opt-out e Agenda Online.
- Cada bounded context mantém sua fonte de verdade. Entre aplicações, use identificadores de negócio e contratos de integração. São vedados compartilhamento de bancos, tabelas, entidades JPA e outros modelos persistentes, bem como chaves estrangeiras entre bancos de contextos diferentes.
- Preserve a autorização pelo Opt-in original na transação PostgreSQL da consulta ou materialização, com revalidação e locks com Opt-out. Projeções assíncronas não substituem a decisão autoritativa. O ADR 0007 aprova dois executáveis da Signatária sobre o mesmo schema, com biblioteca interna de processamento exclusiva da instituição. Outras extrações exigem justificativa e revisão própria. [Agenda Online](docs/agenda-online.md#autorização-e-concorrência) · [ADR 0007](docs/adr/0007-topologia-operacional-api-worker.md)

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

- Consulte o [roadmap](docs/roadmap.md) e a [arquitetura](docs/arquitetura.md). O monorepo contém `duplicata-escritural-financiamento-api`, `duplicata-escritural-signataria-api` e `duplicata-escritural-signataria-worker` como executáveis. `duplicata-escritural-signataria-processamento` é biblioteca interna. A raiz Gradle é `duplicata-escritural-plataforma`, no diretório `duplicata-escritural-financiamento`. Reimporte o Gradle no IntelliJ após mudanças de subprojetos.
- Preserve a consulta HTTP legada síncrona e paginada, sem snapshot entre páginas. A elegibilidade 5.1 exige valor nominal positivo e representável em centavos e vencimento posterior à data comercial. Preserve resultados, motivos, precedência, ordem, metadados e falhas tipadas. A avaliação é interna e transitória, sem endpoint ou persistência, com relógio UTC injetável e uma data comercial por página em `America/Sao_Paulo`. [Elegibilidade](docs/elegibilidade-duplicatas.md) · [Consulta legada](docs/autorizacao-consulta.md)
- Na Signatária, preserve CNPJ numérico e alfanumérico, recebimento durável, idempotência transacional e Escrituração assíncrona com IUD simulado. Exija habilitação explícita dos agendadores. Avalie disponibilidade internamente. No perfil `local`, os totais de Carteira e Duplicata por IUD usam só a fotografia da Agenda e preservam o Opt-in original. [Escrituração Manual](docs/escrituracao-manual.md) · [Agenda Online](docs/agenda-online.md#consultas-de-carteira)
- Preserve a origem configurada, uma operação por chamada do adapter RDE `local` (5.4.7) e a jornada interna e transitória (5.4.8), com submissão separada da retomada por leitura, recibos assíncronos, correlação, limites de polling e paginação, falhas tipadas e semântica da fotografia financeira. Comando de resultado indeterminado segue sem reenvio automático. [Jornada RDE](docs/adapter-rde-banco-dup.md#jornada-do-financiador)
- Preserve a identidade legada da persistência e da configuração local quando tecnicamente necessária. Renomear aplicação ou package não justifica migrar dados ou renomear a infraestrutura. [Identidades e configuração local](infra/local/README.md)
- API e Worker da Signatária estão na `main`, com aceite operacional e imagens próprias no GHCR. O piloto Kafka é interno e optativo em `local`. Quando ativo, a API grava a Outbox transacional e o Worker publica e consome. A varredura PostgreSQL cobre a recuperação. [ADR 0006](docs/adr/0006-publicacao-duravel-e-idempotencia.md) · [ADR 0007](docs/adr/0007-topologia-operacional-api-worker.md)
- O deployment remoto da 4.5.3 está postergado até o final do projeto, sem contratação de infraestrutura. [Continuous Delivery](docs/continuous-delivery.md)

## Princípios de engenharia e convenções Java

- Aplique YAGNI. Derive fronteiras e tecnologias do problema e da responsabilidade. Reuse o projeto, Java e Spring antes de introduzir bibliotecas, frameworks ou infraestrutura. Justifique necessidade, compatibilidade e custo de manutenção de novas dependências. Mude versões deliberadamente e isole atualizações estruturais.
- Organize adapters, controllers e repositórios por capacidade de negócio. Mantenha no mesmo processo capacidades que compartilham invariantes, transações, ownership ou ciclo de vida. Justifique serviços independentes por necessidades concretas, como fronteira externa, deploy e escala próprios ou isolamento operacional.
- Use DDD para linguagem, responsabilidade e invariantes, com agregados e entidades com comportamento quando protegerem consistência. Use portas hexagonais para contratos ou fronteiras reais, desacoplamento significativo ou substituição necessária. Adapters isolam transporte e persistência e mapeiam modelos explícitos. Preserve `GatewayEscrituradora` em exemplos históricos e avalie sua responsabilidade antes de alterar usos existentes.
- Escreva Java explícito, com nomes precisos, coesão, baixo acoplamento, composição, imutabilidade quando apropriada e APIs simples. Evite herança artificial, booleanos ambíguos, utilitários genéricos e abstrações especulativas. Considere chamadores e dados existentes antes de mudar contratos.
- Prefira português para capacidades e conceitos de negócio. Preserve termos técnicos consolidados. Nomeie aplicações `duplicata-escritural-{capacidade}` ou `duplicata-escritural-{capacidade}-{tipo}` quando o tipo explicitar a responsabilidade.
- Preserve Java 21, Spring Boot 4.1.x, Gradle 9.8, Kotlin DSL e JUnit. Use o Wrapper versionado e consulte os builds para versões exatas. Modele ferramentas MCP por caso de uso útil aos agentes, sem espelhar endpoints REST.

## Persistência, integrações, resiliência e observabilidade

### Persistência, transações e eventos

- Evolua o PostgreSQL com migrations Flyway versionadas, preservando integridade e registros existentes. Valide o schema e mantenha evolução automática fora dos ambientes relevantes. Use constraints, unicidade e índices conforme invariantes e padrões de acesso comprovados.
- Use Spring Data JPA como padrão. Prefira Derived Queries, JPQL, projeções e locks JPA quando atendam às garantias. Use SQL nativo com justificativa técnica concreta, preferencialmente via Spring Data JPA. Use JDBC ou JdbcClient só com vantagem técnica demonstrável sobre as alternativas anteriores. Mera conveniência é insuficiente para substituir JPA. Justifique exceções em Implementation Strategy, Architecture Review e Code Review. Transações, integridade, desempenho e concorrência prevalecem sobre preferência tecnológica.
- Em operações financeiras e mudanças de estado, avalie reenvio, timeout após processamento, duplicidade, redelivery e concorrência. Distinga idempotência HTTP e de processamento. Quando exigida, documente chave, gerador, escopo, retenção e comportamento sob repetição e concorrência.
- Proteja invariantes concorrentes na fronteira compartilhada entre instâncias. Escolha constraint, operação atômica, locking ou isolamento transacional conforme disputa, consistência, falha parcial e recuperação. Trava em memória só protege a própria instância.
- Introduza Kafka apenas por necessidade concreta de integração, processamento assíncrono ou múltiplos consumidores. Avalie entrega at-least-once, duplicidade, consumidor idempotente, ordenação, retries, DLQ, grupos, evolução de schema e observabilidade. Evite pressupor exactly-once ponta a ponta. Para persistir estado e publicar eventos com consistência, evite dual write ingênuo e avalie Transactional Outbox.

### APIs e dependências externas

- Preserve contratos explícitos, validação de entrada, status HTTP adequados, erros previsíveis e compatibilidade ou versionamento deliberado. Controllers coordenam transporte. As regras de negócio ficam no domínio ou na aplicação. Mantenha DTOs e modelos persistentes fora do domínio e de contratos alheios.
- Preserve no Banco DUP o contrato local autenticado, os timeouts de conexão e leitura e a propagação de falhas tipadas de HTTP, transporte, timeout ou resposta incompatível. Indisponibilidade e autorização recusada devem chegar como falhas, sem página vazia ou avaliação.
- Considere timeout, indisponibilidade, rate limit, correlação e observabilidade em fronteiras distribuídas. Cache, retry automático e circuit breaker ficam fora da integração atual. Só os introduza com necessidade concreta e comportamento seguro. Para retry, avalie idempotência, timeout após processamento, elegibilidade, limites e backoff.

### Observabilidade

- Preserve health checks, logs estruturados, métricas, tracing e correlação. Em integração e processamento, distinga rejeição de negócio, indisponibilidade e falha inesperada. Identifique operação e resultado com níveis, campos e cardinalidade adequados. Exclua payloads e credenciais. Ao mudar métricas, considere consumidores e indicadores. [Nomes, profiles, coleta, painéis e testes PromQL](docs/observabilidade.md)

## Governança documental

Avalie impacto documental desde a definição do escopo. Consulte ADRs aplicáveis e formalize decisões arquiteturais relevantes com aprovação. Preserve o histórico ao complementar ou suceder ADRs e atualize índice e diagramas afetados quando aplicável.

Antes de solicitar commit, PR ou merge, confira a [Definition of Done](docs/roadmap.md#critérios-de-conclusão) e a consistência entre código, README, roadmap, diagramas, contratos, exemplos e fontes oficiais afetados. Identifique o que está implementado, aprovado, proposto, planejado ou condicionado. Use README para o portfólio, Wiki para navegação de negócio, produto, gestão e engenharia e `docs/` para referência técnica versionada. Prefira português, preserve termos técnicos consolidados e use links e diagramas úteis para evitar duplicação.

Utilize linguagem técnica, objetiva e impessoal em commits, PRs, ADRs, README, roadmap e Wiki. Registre resultados, decisões, evidências e referências verificáveis, evitando narrativas sobre interações entre agentes e mantenedores. Prefira descrever o resultado da validação em vez de quem o confirmou. Preserve os registros formais de aprovação, a rastreabilidade das evidências e a transparência sobre limitações relevantes.

Identifique páginas da Wiki afetadas e o estado da atualização. A Wiki aponta para docs e ADRs versionados e reflete a `main` publicada. Edição e publicação exigem o escopo autorizado.

Em mudanças de segurança ou operação com comportamento observável, registre evidências visuais dos fluxos válidos e bloqueados e do painel quando houver sinal operacional. Use dados fictícios, exclua conteúdo sensível e associe cada captura à revisão, ao cenário, aos comandos de reprodução e às asserções automatizadas correspondentes. Registre no aceite as capturas pendentes e o procedimento para obtê-las.

No domínio regulado, registre origem, versão ou data e seções das fontes oficiais públicas. Distinga requisitos regulatórios, contratos públicos, hipóteses, simulações e decisões internas. Atribua às instituições reais só características comprovadas publicamente. Exclua informações proprietárias ou confidenciais.

## Processo de implementação, testes e Code Review

1. **Delimite o trabalho.** Leia escopo, instruções, código, contratos e decisões afetadas. Identifique comportamento esperado, chamadores e riscos. Em mudanças não triviais, avalie alternativas e registre a estratégia da menor solução suficiente.
2. **Revise a arquitetura.** Antes de mudanças significativas, exponha problema, alternativas, decisão, trade-offs e consequências. Confira fronteiras de roteamento e interoperabilidade do Banco DUP, autoridade sobre ativos externos e distinção entre Escrituração e Registro. Resolva conflitos entre decisão, contrato e código antes de implementar. Preserve o contexto dos ADRs.
3. **Implemente no escopo.** Preserve contratos, comportamento dos chamadores e dados existentes. Trate incompatibilidades e falhas concorrentes pertinentes.
4. **Verifique pelo risco.** Use testes unitários para regras determinísticas, integração para contratos e fronteiras reais e Testcontainers quando a infraestrutura afetar o resultado. Exercite comportamentos e falhas relevantes. Reuse fixtures adequadas e evite testes ou mocks que só reproduzam detalhes internos.
5. **Revise a entrega.** Confira arquivos rastreados, novos e índice. Execute `git diff --check` e, antes do commit, `git diff --cached --check`. Revise regressões, contratos, dependências, segurança, avisos, segredos e saídas geradas. Mantenha `.gradle/`, `build/`, `out/`, `.idea/`, `*.class` e saídas locais fora do Git. Preserve scripts, JAR e propriedades do Wrapper. Atualize ADRs e diagramas afetados com o estado implementado e preserve seu histórico.
6. **Registre evidências.** Informe comandos, resultados e pendências. Quando precisar contar testes, use os relatórios. Distinga revisão local, CI, merge e validação operacional. Antes de integrar, confira as evidências de aprovação de Code Review e do check obrigatório **Build e testes** do GitHub Actions para a revisão candidata. Execute separadamente cada operação Git autorizada no escopo concedido.

### Seleção das verificações

- Mudança de comportamento exige compilação do módulo afetado e testes relevantes. Amplie por impacto entre módulos, infraestrutura, dependência estrutural ou critério de aceite. Para build completo local, use `./gradlew clean build` ou `.\gradlew.bat clean build` no Windows.
- Para texto, revise links, consistência, formatação e diff. Use validação específica de configuração ou artefato quando necessária. Reuse evidências equivalentes do mesmo código sem dispensar a CI obrigatória. Informe apenas testes executados e registre falhas, limitações de ambiente e verificações pendentes.
- Em PR para a `main` e push na `main`, **Build e testes** executa build completo e PromQL. Siga o [guia de observabilidade](docs/observabilidade.md) para validar regras PromQL e indicadores alterados ou exigidos pelo aceite.


## Skills, Ponytail e referências documentais

| Skill | Quando usar |
|---|---|
| [implementation-strategy](.agents/skills/implementation-strategy/SKILL.md) | Antes de mudança não trivial, para delimitar comportamento, escopo, riscos e solução mínima. |
| [architecture-review](.agents/skills/architecture-review/SKILL.md) | Antes de mudanças materiais de fronteira, contrato arquitetural, dependência estrutural ou operação. Reuse a análise inicial e aprofunde os trade-offs. |
| [code-change-verification](.agents/skills/code-change-verification/SKILL.md) | Após mudanças relevantes, para selecionar evidências e revisar diff, escopo, segurança e regressões. |

Use Ponytail quando disponível e pertinente para reduzir complexidade, abstrações, dependências e serviços desnecessários. Preserve correção, segurança, cobertura, legibilidade e decisões arquiteturais. Reuse revisão equivalente. As obrigações deste arquivo valem mesmo sem a skill ou o plugin.

Consulte as fontes conforme a mudança e confirme o estado no código, configuração e [roadmap](docs/roadmap.md).

- [README](README.md) · [Ambiente local](infra/local/README.md) · [Arquitetura](docs/arquitetura.md) · [Índice de ADRs](docs/adr/README.md)
- [Processamento assíncrono](docs/processamento-assincrono-escrituracao.md) · [Workflow de CI](.github/workflows/ci.yml) · [Continuous Delivery](docs/continuous-delivery.md)
