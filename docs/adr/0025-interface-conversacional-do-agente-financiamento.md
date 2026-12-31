# ADR 0025 — Interface conversacional do Agente de Financiamento

**Status** — Decisão arquitetural aceita. Incremento 1 aprovado em Code Review. Retomada web e navegação para registro de interesse aguardam implementação em incrementos próprios.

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

## Incrementos e critérios de aceite

| Incremento | Critérios |
| --- | --- |
| **1. Conversa, revisão e resultado** | Verificar as duas operações e seus valores em MCP HTTPS. Confirmar correspondência entre premissas exibidas e argumentos usados, recusa por CSRF, sessão, credencial e origem, consumo atômico sob concorrência, prazo cumulativo, redescoberta e ausência de reenvio. Abstenção e cancelamento deixam zero consultas financeiras. Resposta incompatível é sanitizada. Verificar regressões da CLI e capturas reais dos resultados e bloqueios. |
| **2. Retomada explícita** | Proposta aceita com implementação pendente. Retomar somente as premissas da última simulação válida, preservar Agenda e ordem dos IUDs, mostrar os campos reaproveitados e exigir nova confirmação. Verificar isolamento, limite de memória e descarte conforme o ADR 0017. |
| **3. Navegação para registro independente** | Proposta aceita com implementação pendente. Após `ATENDIDO`, oferecer navegação sem dados financeiros para `/intencoes`. O operador usa sua sessão própria no Banco DUP, informa as premissas, confere a revisão calculada ali e confirma o registro. O fluxo verifica protocolo após commit, repetição e bloqueio após Opt-out. A redigitação evita transferência de estado entre sessões. |

## Evidência e documentação

O roteiro liga as capturas da interface real às asserções de navegador, ao transporte MCP HTTPS e às contagens de leituras do Banco DUP. O modelo e a RDE são simulados na fixture. A sessão web, a negociação MCP e os cálculos Java são exercitados no servidor. [Capturas e reprodução](../evidencias/interface-conversacional/README.md)

O build offline do Agente aprovou 205 testes. O Banco DUP aprovou 73 testes na seleção de configuração e transporte MCP, incluindo a interface HTTPS, a captura em Chrome e a jornada vertical de RDE com Opt-out. O teste PromQL passou e o replay da amostra confirmou os dois contadores no Grafana. O build integral foi interrompido após falha na rodada vertical de RDE. O cenário passou na repetição focada. O aceite com Ollama real segue pendente.

O índice, o roadmap, o diagrama de containers, o guia do Agente e o ambiente local registram a entrega em revisão. A Wiki pode refletir o aceite futuro nas páginas **Arquitetura**, **Capacidades e contratos** e **Estado e roadmap**, mediante publicação autorizada.
