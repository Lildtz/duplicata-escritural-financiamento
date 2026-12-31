# ADR 0025 — Interface conversacional do Agente de Financiamento

**Status** — Os três incrementos foram integrados à `main` pelo [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78), com CI pós-merge aprovada e publicação no GHCR concluída. O aceite operacional com modelos reais segue pendente.

**Base da decisão** — `d77fb3d0a7646a6ca25440880b2697c1ebdc243d` (`origin/main`). A candidata local parte de `06b962d93e55d5810e5c912b200ab8386b9ffaea`, com a mesma árvore.

## Contexto e decisão

O operador precisa descrever um objetivo, conferir as premissas interpretadas e ler a estimativa financeira em uma jornada web. A CLI já faz interpretação, seleção de ferramenta, validação MCP e explicação determinística. A retomada de premissas é exclusiva da simulação em sessão. O registro de interesse usa uma interface e uma identidade humana próprias no Banco DUP. [Guia do Agente](../agente-financiamento.md) · [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md) · [ADR 0024](0024-registro-de-intencao-de-financiamento.md)

| Alternativa | Consequência |
| --- | --- |
| **Modo web no Agente existente** | Acrescenta HTTPS local e sessão ao bootJAR do Agente. Compartilha a jornada Java com a CLI e conserva o MCP autenticado como fronteira do Banco DUP. |
| Hospedar a conversa no Banco DUP | Reaproveitaria a infraestrutura de páginas da API. A inferência passaria a competir por recursos no processo financeiro ou exigiria um contrato adicional para ser delegada. |
| Executar a CLI como subprocesso da web | Reaproveitaria o bootJAR como está. A web passaria a interpretar fluxos de terminal e gerenciar processos durante a espera humana. |
| Navegador como cliente MCP | Levaria a gestão de credenciais e protocolo para o navegador. Ainda seria necessário um servidor para a inferência e a confirmação. |

Adotar `--web` no Agente, com Spring MVC, Security e Thymeleaf, seguindo a tecnologia de formulários já adotada no projeto. A CLI continua iniciando como aplicação sem servidor HTTP. O piloto tem um operador local por instância. O Agente usa o catálogo de leitura vigente e chama pelo servidor `simular_desconto_duplicatas` ou `planejar_financiamento`. O Banco DUP valida identidade, escopo e recorte e calcula em Java. A Signatária mantém a autoridade sobre a fotografia da Agenda e o Opt-in. [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) · [ADR 0021](0021-planejamento-inteligente-de-financiamento.md) · [ADR 0022](0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md)

## Incremento 1 — Conversa, revisão e resultado

- **Identidade e transporte.** HTTPS direto em `127.0.0.1`, porta própria e certificado confiável. Conta web própria provisionada com hash BCrypt. O Bearer de leitura do Agente web é provisionado separadamente da conta humana, da CLI, da RDE e do Banco DUP e fica no servidor. O cookie `DUPCONVERSA` é host-only, limitado a `/conversa`, com `Secure`, `HttpOnly` e `SameSite=Strict`. A sessão muda de identificador no login, expira após 15 minutos de inatividade e é invalidada no logout. Os POSTs exigem CSRF. A aplicação recusa cabeçalhos de autenticação direta, origem divergente e encaminhamento por proxy.
- **Preparação e confirmação.** Um pedido usa descoberta autenticada, validação estrita dos schemas locais e uma interpretação. A tela apresenta o conjunto imutável de argumentos. A sessão guarda uma proposta por vez, com referência opaca válida por cinco minutos. A confirmação recebe referência e CSRF e consome a proposta atomicamente antes de abrir outro cliente MCP. Cancelamento, duplicidade, sessão alheia e proposta vencida encerram a ação antes da consulta financeira. Novo pedido substitui a proposta anterior.
- **Redescoberta e prazos.** A confirmação usa a revisão MCP, os schemas e o conjunto de ferramentas redescobertos. Divergência encerra a ação. Preservam-se 30 segundos para descoberta inicial e interpretação, 23 segundos compartilhados por redescoberta e chamada, e 70 segundos de teto ativo agregado. A espera humana fica fora do prazo ativo e dentro da vigência da proposta. Cada confirmação aceita admite no máximo um `tools/call`, sem reenvio automático.
- **Resultado e inferência.** Renderizar apenas a resposta estruturada validada e a explicação determinística. A interface indica fotografia, recorte, condições e motivos disponíveis, preservando ausências. O turno é independente. Usar dados fictícios. Ollama local é o provedor de execução do piloto, com aceite operacional próprio. A CI e as evidências usam um modelo simulado, identificado na tela. [ADR 0018](0018-ai-evals-reproduziveis.md) · [ADR 0019](0019-observabilidade-de-ia.md) · [ADR 0020](0020-seguranca-e-guardrails-de-ia.md) · [ADR 0023](0023-explicabilidade-dos-resultados-financeiros.md)

## Incremento 2 — Retomada explícita

A sessão web retém as premissas da última simulação confirmada com resposta válida sem erro. Reutiliza o recorte e a projeção do ADR 0017, limitados a 2 KiB UTF-8. Cada retomada envia ao modelo apenas o ajuste solicitado e essas premissas, sob o limite de 4 KiB UTF-8 para a entrada combinada. **Retomar simulação** oferece somente a ferramenta de simulação ao modelo, preserva a Agenda e a ordem dos IUDs e identifica na revisão as condições reaproveitadas. A nova consulta exige confirmação explícita, consome sua própria proposta e redescobre o catálogo MCP com os prazos do incremento 1.

Um pedido completo continua independente. Planejamento não alimenta a memória de simulação. Cancelamento e falhas reconhecidamente locais preservam as premissas anteriores. Recusa de acesso e falha incerta descartam a memória. **Limpar premissas da sessão** descarta também a proposta pendente. A expiração e o logout invalidam a sessão. O servidor retém somente as premissas autorizadas. A comparação financeira documenta duas respostas calculadas e validadas na mesma sessão da fixture, sem alimentar o modelo com resultados ou transcrições. [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md) · [Capturas e reprodução](../evidencias/interface-conversacional/README.md#retomada-da-simulação)

## Incremento 3 — Navegação para registro independente

Quando o resultado MCP validado do planejamento é `ATENDIDO`, o Agente exibe **Abrir registro de interesse no Banco DUP**. O destino tem o caminho fixo `/intencoes` na origem HTTPS já configurada para o MCP. O navegador segue o link por GET, sem parâmetros, fragmento, Referer ou transferência de sessão. A origem do destino é provisionada pela configuração do Agente.

A interface do Banco DUP exige sua própria autenticação e autorização. O operador informa as premissas no formulário e confere a composição calculada na revisão do Banco DUP. Somente o clique **Registrar interesse no financiamento** confirma a revisão exibida. O caso de uso do ADR 0024 revalida a autorização na Signatária e emite o protocolo após o commit. Se o Opt-out já estiver efetivo na revalidação, o Banco DUP bloqueia a confirmação. A repetição de uma revisão registrada recupera o mesmo protocolo. [ADR 0024](0024-registro-de-intencao-de-financiamento.md) · [Jornada integrada e reprodução](../evidencias/interface-conversacional/registro/README.md)

## Incrementos e critérios de aceite

| Incremento | Critérios |
| --- | --- |
| **1. Conversa, revisão e resultado** | Verificar as duas operações e seus valores em MCP HTTPS. Confirmar correspondência entre premissas exibidas e argumentos usados, recusa por CSRF, sessão, credencial e origem, consumo atômico sob concorrência, prazo cumulativo, redescoberta e ausência de reenvio. Abstenção e cancelamento deixam zero consultas financeiras. Resposta incompatível é sanitizada. Verificar regressões da CLI e capturas reais dos resultados e bloqueios. |
| **2. Retomada explícita** | Retomar somente as premissas da última simulação válida, preservar Agenda e ordem dos IUDs, mostrar os campos reaproveitados e exigir nova confirmação. Verificar isolamento, limite de memória e descarte conforme o ADR 0017. |
| **3. Navegação para registro independente** | Após `ATENDIDO`, oferecer navegação sem dados financeiros para `/intencoes`. O operador usa sua sessão própria no Banco DUP, informa as premissas, confere a revisão calculada ali e confirma o registro. O fluxo verifica protocolo após commit, repetição e bloqueio após Opt-out. A redigitação evita transferência de estado entre sessões. |

## Integração e publicação

O [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78) integrou à `main` os três incrementos aprovados em Code Review no merge `313c4e504ff602e4a6e34ef6e909524a0ed2987d`, preservando os três commits incrementais.

- **CI pós-merge.** O check **Build e testes** foi aprovado para a revisão integrada.
- **GHCR.** A publicação das imagens da plataforma foi concluída para a revisão integrada. [Continuous Delivery](../continuous-delivery.md#publicação-no-merge-do-adr-0025)
- **Deployment remoto.** Permanece postergado. [Planejamento](../continuous-delivery.md#453--deployment-remoto-postergado)

A confirmação do mantenedor para o merge `313c4e504ff602e4a6e34ef6e909524a0ed2987d` é a fonte das evidências de aprovação da CI pós-merge e de conclusão da publicação no GHCR.

## Evidência e documentação

No incremento 3, o build offline do Agente aprovou 205 testes. A seleção do Banco DUP aprovou 72 testes, incluindo a jornada integrada no Chrome com Signatária e PostgreSQL reais da fixture. A captura de navegador específica dos incrementos anteriores ficou fora desta rodada. As dez capturas do incremento 3 mostram a navegação, o registro, a recuperação do protocolo e o bloqueio após Opt-out. [Jornada integrada e reprodução](../evidencias/interface-conversacional/registro/README.md)

Na verificação do incremento 2, o build offline do Agente aprovou 205 testes. As suítes focadas de configuração e transporte MCP do Banco DUP aprovaram 72 testes, incluindo a retomada HTTPS e as três capturas reais com Chrome. A fixture confirmou os valores de ambas as simulações com as execuções equivalentes da CLI. [Evidência da retomada](../evidencias/interface-conversacional/README.md#retomada-da-simulação)

O roteiro liga as capturas da interface real às asserções de navegador, ao transporte MCP HTTPS e às contagens de leituras do Banco DUP. O modelo e a RDE são simulados na fixture. A sessão web, a negociação MCP e os cálculos Java são exercitados no servidor. [Capturas e reprodução](../evidencias/interface-conversacional/README.md)

O build offline do Agente aprovou 205 testes. O Banco DUP aprovou 73 testes na seleção de configuração e transporte MCP, incluindo a interface HTTPS, a captura em Chrome e a jornada vertical de RDE com Opt-out. O teste PromQL passou e o replay da amostra confirmou os dois contadores no Grafana. O build integral foi interrompido após falha na rodada vertical de RDE. O cenário passou na repetição focada. O aceite com Ollama real segue pendente.

A atualização das páginas **Arquitetura**, **Capacidades e contratos** e **Estado e roadmap** da Wiki está preparada sobre a revisão integrada. A publicação depende de autorização própria. [Proposta da Wiki](../evidencias/interface-conversacional/proposta-wiki.md)
