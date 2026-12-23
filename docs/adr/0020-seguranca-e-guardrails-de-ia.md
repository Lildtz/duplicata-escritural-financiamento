# ADR 0020 — Segurança e guardrails de IA

**Status** — Decisão arquitetural formalizada. Incrementos 1 a 3 aprovados em Code Review, com P2 do incremento 1 encerrado. Incremento 4 planejado.

**Base** — `main` em `39570e0a7ec6661f4212e98c420af59e3f1d4d76`.

## Contexto

A CLI interpreta pedidos de simulação em português e acessa o Banco DUP por MCP. A consulta regulatória recupera evidências curadas e oferece síntese local optativa. Os ADRs 0013 a 0019 estabelecem transporte, autorização, execução determinística, provedores, consulta regulatória, memória de sessão, avaliações reproduzíveis e observabilidade. O ADR 0020 acrescenta controles nos pontos em que dados entram no modelo, uma proposta se torna chamada e o resultado é publicado.

## Decisão

- **Proposta financeira, contrato MCP e resposta.** Exigir uma única proposta para a ferramenta esperada, argumentos estritos e confirmação do conjunto imutável exibido. Conferir os schemas descobertos com a revisão local e fornecer ao modelo a descrição local. Validar a saída estruturada, a coerência do estado e o recorte confirmado. Conferir taxa, IOF e tarifa quando retornados e renderizar falhas por código conhecido. O Banco DUP mantém OAuth2, vínculo, orçamento de execução e simulação em Java. A Signatária revalida o Opt-in nas leituras protegidas. O schema comprova a forma da proposta. A confirmação demonstra o consentimento sobre os valores exibidos. Ambos admitem que um valor plausível tenha sido inventado durante a interpretação.
- **Provedor externo e memória.** Preservar texto livre e retomada na OpenAI em experimentos explicitamente autorizados e com dados fictícios. Antes de cada turno externo, inclusive da contagem, pedir confirmação do envio, informando o destino e as categorias de dados, incluindo premissas retomadas. Aplicar destino fixo, projeção de dados e orçamento. A classificação de texto livre como fictício depende do operador. `store=false` é uma configuração do adapter. A sessão permanece local e efêmera, vinculada à credencial, ao destino e ao provedor fixados no início. Revisar a deduplicação do orçamento para evitar manter pedidos brutos além das premissas da sessão.
- **RAG e resposta regulatória.** Preservar busca lexical, complemento semântico e síntese generativa optativa no Ollama. Aprovar revisões de catálogo com digest esperado obtido fora do diretório candidato. Tratar pergunta, evidências e saída gerada como dados. Aplicar cobertura temporal antes da síntese, validar referências por afirmação e resolver URLs e localizadores pelo catálogo aprovado. Apresentar a síntese como informativa junto às evidências. Suprimir síntese incompatível e preservar evidências válidas. O suporte factual de cada afirmação permanece sujeito a avaliação por amostragem.
- **Observabilidade e avaliações.** Reutilizar modelos simulados, snapshots OpenMetrics, correlação técnica, Prometheus e Grafana. Publicar motivos de decisão com vocabulário finito, excluindo prompts, argumentos, credenciais, conteúdo de evidências e identificadores de negócio. Um bloqueio representa a decisão de um controle e pode ter origem em erro, ambiguidade ou manipulação.

### Fronteiras de confiança

As conexões tracejadas indicam os controles dos incrementos planejados. O fluxo financeiro já usa confirmação humana e autorização independente na API.

```mermaid
flowchart LR
    U[Operador] -->|Pedido e confirmação| A[CLI financeira]
    A <-->|Premissas confirmadas da sessão| M[Memória local]
    A -->|Pedido e definição local| O[Ollama local]
    A -->|ENVIAR antes da contagem e orçamento| E[OpenAI optativa]
    O -->|Proposta de argumentos| A
    E -->|Proposta de argumentos| A
    A -->|Contrato local e uma proposta confirmada| D[Banco DUP via MCP HTTPS]
    D -->|Vínculo e leitura RDE| S[Signatária e Opt-in]
    D -->|Resposta estruturada conferida pela CLI| A
    U -->|Consulta regulatória explícita| R[Subprocesso MCP stdio]
    V[Digest aprovado em configuração independente] -->|Validação do catálogo externo| C[Catálogo com revisão aprovada]
    C -->|Evidências e cobertura| R
    R -->|Pergunta e evidências elegíveis| O
    O -->|Proposta de síntese validada antes da publicação| R
    A -.->|Etapa e decisão sem dados de negócio| T[OpenMetrics e Grafana]
    R -.->|Etapa e decisão sem conteúdo| T
```

## Alternativas e consequências

| Decisão | Alternativas e trade-offs |
| --- | --- |
| Proposta financeira | Reforçar o prompt conserva a experiência e cobre instruções de abstenção, com limites de verificabilidade. Entrada estruturada comprovaria a origem de cada premissa com maior esforço do operador. A proposta em linguagem natural com validação e confirmação preserva a capacidade atual e mantém a decisão de execução fora do modelo. |
| OpenAI | Roteiros fixos permitem verificar a origem do conteúdo enviado, com perda da exploração livre. Ollama exclusivo elimina o envio externo e a experiência multi-provider. A confirmação prévia conserva ambos os provedores, adiciona uma interação e mantém a classificação do texto sob responsabilidade do operador. |
| Síntese regulatória | Renderizar notas a partir de IDs eliminaria a prosa gerada e reduziria a capacidade de explicar relações entre evidências. A síntese optativa preserva essa utilidade e mantém a consulta somente por evidências para leitura direta da fonte. |

Os controles cabem nos componentes e dependências adotados e usam as chamadas de inferência previstas. Prompt injection direta ou indireta ainda pode influenciar o conteúdo proposto pelo modelo. A validação, o recorte autorizado e a confirmação limitam seus efeitos observáveis.

## Incrementos e aceite

| Incremento | Aceite |
| --- | --- |
| **1. Proposta financeira, contrato MCP e resposta** | Modelo simulado cobre abstenção, proposta inválida e proposta formalmente válida com taxa ausente do pedido. As duas primeiras encerram antes de confirmar. A terceira chega à revisão humana e, ao ser cancelada, termina sem `tools/call` ou RDE. Pedido completo confirmado gera uma chamada com os mesmos argumentos. Verificar descoberta incompatível, JSON estrito, divergência de Agenda, IUD, taxa ou custos, descarte de resposta incompatível e autorização no transporte HTTPS. |
| **2. Envio externo e memória** | Provar com HTTP simulado zero chamadas de contagem e geração após recusa de envio. Verificar isolamento entre sessões, descarte em recusa, encerramento e exclusão de dados sensíveis dos artefatos. |
| **3. Catálogo e síntese regulatória** | Verificar revisão aprovada, dados instrucionais tratados como evidência, referência fora do contexto, data sem cobertura e resposta incompatível. Conservar resultados positivos e as evidências em caso de abstenção. |
| **4. Observabilidade e consolidação** | Consolidar regressões no check **Build e testes**, verificar cardinalidade, consultas PromQL e isolamento de falhas de telemetria. Capturar o Grafana com contagens de motivos de bloqueio confirmadas pelas fixtures simuladas. |

### Verificação local do incremento 1

O Gradle offline gerou os bootJARs do agente e do Banco DUP. Os relatórios JUnit registram 92 testes do agente, 57 testes de transporte e configuração MCP e um teste vertical com Opt-out durante o lote. Os seletores de modelos reais permaneceram desativados. A verificação HTTPS compara os dois schemas publicados com `simulacao-mcp-v1.json`. Mudanças no contrato publicado exigem atualização coordenada do recurso local e dessa verificação.

### Encerramento do P2

O incremento 1 foi aprovado em Code Review após a correção da validação de respostas financeiras. A CLI exige custos em `CALCULADA`, verifica a cobertura do recorte pelas selecionadas e exclusões sem sobreposição e confere os IUDs calculados contra os selecionados. As respostas preservam a indeterminação nominal ou financeira e a ausência justificada de valores. Os cálculos permanecem no Banco DUP. A verificação da correção aprovou 103 testes do agente e 38 testes MCP HTTPS offline, com modelos simulados.

### Incremento 2 — Envio externo e memória

Em cada turno OpenAI, a CLI apresenta `https://api.openai.com/v1` e as categorias enviadas. `ENVIAR` autoriza a contagem e uma geração do mesmo turno. O adapter exige a confirmação no contexto interno antes de iniciar a contagem. A espera do operador ocorre antes do prazo ativo. A confirmação financeira continua exigindo `SIM` após a interpretação. Recusa, entrada inválida na confirmação ou EOF encerram o turno antes de qualquer requisição OpenAI e descartam as premissas da sessão.

As credenciais têm destinos distintos. O fluxo rejeita reutilização da mesma credencial na seleção do provedor e bloqueia a presença do Bearer MCP ou da chave OpenAI no pedido externo. A chave segue no cabeçalho do provedor e o Bearer segue no MCP. O operador continua responsável pelo uso de dados fictícios no texto livre. A retomada recebe só as premissas autorizadas da sessão. O orçamento preserva a deduplicação por impressão SHA-256 com sal efêmero, sem retenção do pedido bruto. A consulta regulatória continua em subprocesso com ambiente mínimo.

A etapa `envio_externo` registra `autorizado`, `recusado` ou `credencial_bloqueada` para o bloqueio do Bearer na CLI. O adapter também recusa a chave OpenAI presente no corpo. Os rótulos são fixos e acrescentam até nove séries à jornada financeira. A decisão de envio fica separada da confirmação financeira. [Guia do agente](../agente-financiamento.md#seleção-do-provedor)

O incremento 2 foi aprovado em Code Review. O build offline do agente passou com 111 testes. A regressão MCP HTTPS passou com 38 testes. No servidor HTTP simulado, a recusa e o EOF produziram zero requisições. O replay confirmou dois envios autorizados, um recusado e uma chamada MCP. [Capturas e reprodução](../evidencias/guardrails/README.md)

### Incremento 3 — Catálogo e síntese regulatória

O catálogo externo exige o par `--catalogo DIRETÓRIO --catalogo-sha256 DIGEST_APROVADO` na inicialização da CLI, do servidor MCP stdio ou da indexação. A configuração do operador fornece o digest revisado por um canal independente. A inicialização verifica os bytes que serão carregados. O manifesto candidato fica disponível à curadoria e o catálogo empacotado usa seu manifesto distribuído no próprio artefato.

A busca lexical e o complemento semântico mantêm o catálogo aprovado e o recorte temporal. Se houver data explícita, a síntese recebe apenas evidências com cobertura verificada para essa data. Uma resposta de síntese exige envelope compatível e referências únicas por afirmação, resolvidas no subconjunto enviado ao Ollama. A síntese inválida é descartada por inteiro, com preservação das evidências recuperadas. A validade das referências e da cobertura explícita comprova a relação com os registros recuperados. O suporte factual da prosa continua sujeito a conferência nas fontes. [Guia da consulta regulatória](../consulta-regulatoria.md#síntese-contextualizada-optativa)

O incremento 3 foi aprovado em Code Review. O Gradle offline aprovou 70 testes do módulo regulatório e três testes do modo regulatório do agente. As fixtures mantiveram os caminhos lexical, semântico e MCP stdio e confirmaram zero requisições ao Ollama simulado para a data sem cobertura e para a revisão recusada. O replay registrou uma síntese gerada, uma síntese descartada e uma consulta sem cobertura. [Capturas e reprodução](../evidencias/guardrails/rag.md)

## Plano de evidências visuais

Executar as fixtures do incremento 1 a partir da raiz do repositório.

```powershell
$env:CI = 'true'
.\gradlew.bat --offline :duplicata-escritural-agente-financiamento:test --tests '*JornadaSimulacaoTests' `
    :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests'
```

| Captura | Fixture e resultado esperado |
| --- | --- |
| Simulação confirmada | `executaUmaSimulacaoSomenteDepoisDaConfirmacao`. Premissas fictícias exibidas, uma chamada financeira e estado `CALCULADA`. |
| Proposta inválida | `propostaInvalidaEncerraAntesDaConfirmacao`. Premissa obrigatória ausente ou JSON incompatível, com `ARGUMENTOS_INVALIDOS` antes do `SIM`. |
| Proposta plausível cancelada | `taxaPropostaMasAusenteNoPedidoFicaSujeitaAConfirmacao`. Taxa proposta visível, cancelamento e nenhuma chamada financeira. |
| Saída incompatível | `descartaRespostaDeOutraAgendaAntesDeAtualizarAMemoria`. Turno rejeitado, sem saída financeira e com memória descartada. |
| Grafana | `correlacionaTurnoConfirmadoComBancoESinalizaCancelamentoEAbstencao`. Uma chamada confirmada e resultados distintos de rejeição, abstenção e cancelamento. Importar o snapshot isolado conforme o [guia de observabilidade de IA](../observabilidade-ia.md). |

Capturar os recortes da saída da fixture ou do relatório JUnit, com os valores e estados esperados. O painel com motivos específicos dos bloqueios pertence ao incremento 4.

Registrar revisão, versões, comando, fixture, timestamp do snapshot, consulta PromQL e resultado esperado de cada captura. Publicar apenas recortes com dados fictícios e sem credenciais. Vincular as imagens às asserções automatizadas. As capturas do incremento 1 estão planejadas. [Evidências do incremento 2](../evidencias/guardrails/README.md) · [Evidências do incremento 3](../evidencias/guardrails/rag.md)

## Impactos documentais

Atualizar o índice de ADRs, o roadmap, a arquitetura e o guia do agente com o incremento 1. Atualizar os guias de consulta regulatória e observabilidade conforme os incrementos correspondentes. A diretriz permanente de evidências visuais consta no [AGENTS.md](../../AGENTS.md#governança-documental). As páginas **Arquitetura**, **Capacidades e contratos**, **Consulta regulatória** e **Estado e roadmap** da Wiki ficam pendentes de integração e autorização própria.
