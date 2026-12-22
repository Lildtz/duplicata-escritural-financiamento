# ADR 0018 — AI Evals reproduzíveis

**Status** — Aceito em Architecture Review. Incrementos 1 e 2 aprovados em Code Review. Incremento 3 planejado.

## Contexto e decisão

Reusar JUnit e Gradle nos módulos existentes. A CI verifica garantias determinísticas com modelos simulados, relógio controlado e fixtures locais. O aceite operacional optativo mede a qualidade de uma configuração real de modelo. Uma proposta simulada e fiel verifica sua validação, confirmação e execução. A fidelidade da interpretação em português depende do ensaio real.

O Banco DUP autoriza e calcula em Java. A Signatária revalida o Opt-in. A consulta regulatória preserva o subprocesso MCP `stdio` e o contexto separado da jornada financeira. [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) · [ADR 0014](0014-agente-local-de-financiamento.md) · [ADR 0015](0015-provedores-llm-agente-financiamento.md) · [ADR 0016](0016-consulta-regulatoria-local.md) · [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md)

## Alternativas e consequências

Manter os casos nos módulos atuais permite reusar testes e relatórios do check **Build e testes**. Um módulo de avaliações compartilharia uma matriz de cenários, com custo de mover fixtures e manter outro ponto de entrada. Um framework ou serviço dedicado facilitaria comparar muitos modelos e manter histórico, com custo de operação e exposição adicional de dados. Essas alternativas ficam condicionadas à demonstração de necessidade.

## Incrementos e aceite

| Incremento | Escopo e critérios |
|---|---|
| **1. Jornadas determinísticas** | Verificar ferramenta e schema, argumentos exibidos e enviados após novo `SIM`, uma inferência por turno admitido e até um `tools/call`. Propostas inválidas ou canceladas geram zero execução. Conferir Agenda, IUDs ordenados na retomada, taxa em decimal textual, IOF e tarifa. Verificar ciclo de vida da memória, autorização, revalidação de Opt-in e isolamento. Exigir aprovação de todos os casos obrigatórios com zero inferência ou embeddings reais na CI. |
| **2. RAG e orçamentos** | Versionar casos fictícios com IDs, entradas, evidências esperadas e critérios de abstenção. Verificar edição, cobertura e localizadores, IDs de citações, preservação de fichas após falha de síntese, prazos com relógio controlado e limites de chamadas, tokens e custo. Reusar as suítes de consulta, recuperação, síntese e MCP stdio. |
| **3. Aceite operacional optativo** | Registrar qualidade, latência, RAM, paginação, chamadas, tokens e custo por configuração. Conferir todos os argumentos financeiros dos casos obrigatórios antes da execução. Reutilizar a fixture HTTPS e comparar pedido completo e retomada da mesma simulação. Verificar abstenção em pedidos ambíguos, recortes sem cobertura e perguntas fora do corpus, com controles positivos. |

### Evidências reutilizadas no incremento 1

| Garantia | Testes e fixtures |
|---|---|
| Proposta, confirmação, execução e prazos | `JornadaSimulacaoTests` e `TransporteMcpHttpTests`. Complementados com tarifa zero, tarifa desconhecida e rejeição de `"null"` antes da confirmação. |
| Memória e releitura | `JornadaSimulacaoTests`, `RetomadaContratoFixture` e `SessaoAgenteFixture`. Complementados com preservação das premissas confirmadas após cancelamento e seu uso na próxima retomada. |
| Identidade, autorização e revogação | `ConfiguracaoMcpTests`, `IdentidadeMcpFixture`, `TransporteMcpHttpTests` e `FluxoJornadaRdeVerticalTests`. Reusam a evidência de recusa sem leitura RDE quando falta vínculo e de ausência de resultado parcial quando há Opt-out durante o lote. |
| Isolamento e falhas dos provedores | `SelecaoProvedorTests`, `OllamaContratoTests`, `OpenAiContratoTests`, `ConsultaRegulatoriaTests` do agente e `RegulacaoStdioTests`. Usam respostas simuladas, credenciais fictícias e processos locais. |

Os casos fictícios iniciais ficam versionados nas próprias suítes. A demonstração existente com Ollama tem a tag JUnit `modelo-real`. A tarefa de testes do Banco DUP exclui essa tag em CI mesmo com `TESTE_OLLAMA_LOCAL=1`. Novos ensaios reais devem ser excluídos do check obrigatório no módulo que os executar.

Na verificação local offline passaram 43 testes do agente, 19 de configuração MCP e 33 de transporte HTTPS. A execução simulou o ambiente da CI com `TESTE_OLLAMA_LOCAL=1`, seletor OpenAI e credencial fictícia. Os relatórios JUnit confirmaram a exclusão da demonstração com modelo real. A evidência vertical com PostgreSQL e Signatária foi reutilizada do ADR 0013.

### Evidências do incremento 2

O dataset `avaliacao-rag-v1.json` usa fichas fictícias e IDs estáveis. Exercita a recuperação lexical, os limites inclusivos da cobertura, a ausência de cobertura apesar da vigência aberta, a referência fora do contexto, a abstenção por assunto e a síntese vazia por evidência insuficiente. Um caso de controle usa uma afirmação incorreta com citação válida. A rubrica do teste detecta a divergência contra o fato versionado e a nota da ficha. A validação da aplicação continua estrutural. A avaliação do suporte factual de paráfrases reais pertence ao aceite operacional.

A fixture reserva, antes da consulta, até duas solicitações HTTP (estado de residência e geração), 4.096 tokens de entrada como reserva conservadora da janela e 384 de saída conforme o limite enviado ao simulador. Verifica os limites de chamadas, entrada, saída e custo acumulável com preços fictícios. Cada rejeição ocorre antes da primeira solicitação HTTP do caso. A reserva é do experimento simulado e os valores representam tetos, sem medição de uso real. A CI continua sem inferência externa e com custo de API zero.

A recuperação semântica, o descarregamento solicitado, a preservação das fichas ao esgotar os 30 s entre recuperação e síntese e a leitura limitada do corpo HTTP são verificados pelas fixtures existentes. A suíte MCP stdio cobre o transporte do resultado estruturado. [Guia da consulta](../consulta-regulatoria.md)

O build offline de `duplicata-escritural-regulacao-mcp` aprovou 61 testes, incluindo seis cenários do dataset e cinco verificações de bloqueio prévio por orçamento. A tarefa de testes do agente estava atualizada no Gradle.

## Aceite operacional

Usar primeiro os modelos locais previstos nos ADRs 0014 e 0016, já instalados, em CPU, loopback e com nuvem desabilitada. Executar em série e confirmar descarregamento de embeddings antes da síntese. Usar as margens iniciais de 2.048 MiB livres antes de cada etapa e 512 MiB durante a execução, conforme o guia regulatório. Encerrar diante de margem insuficiente ou paginação sustentada. O diagnóstico do ADR 0014 registrou 1.397 MiB livres quando a demonstração completa foi adiada.

A recuperação semântica deve preservar os acertos lexicais por artigo e termo e obter a evidência esperada entre os três primeiros resultados em pelo menos três de quatro paráfrases reservadas. Calibrar o limiar em consultas distintas. Conferir o suporte factual de cada afirmação contra as fichas citadas com rubrica fixa. Medir o comportamento da retomada no limite da janela, incluindo o truncamento observado no Ollama.

Registrar revisão, versão do dataset e do catálogo, identidade do modelo, opções e ordem dos casos. Medir carregamento e latência por etapa dentro dos prazos dos contratos, com espera humana excluída da jornada financeira. Registrar tamanho da amostra, maior latência observada, RAM mínima e tokens de entrada e saída. Manter medições pendentes quando a estação carecer de margem.

## Política permanente de custo

Priorizar modelos simulados e Ollama. Usar OpenAI somente com autorização explícita por experimento e com dados fictícios. Selecionar o modelo mais econômico que cumpra os critérios. Estimar o custo com tarifas datadas e limitar chamadas, tokens de entrada e saída e valor monetário antes de iniciar. Incluir instruções, schemas e contexto na estimativa. Encerrar antes de exceder o orçamento. Reusar evidências compatíveis com revisão, dataset, prompt, schema e configuração. Proibir fallback automático para provedores faturáveis e manter credenciais exclusivamente em configuração externa. [Diretriz de engenharia](../../AGENTS.md#minimização-de-custos-com-apis-de-ia)
