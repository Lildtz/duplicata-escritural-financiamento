# ADR 0016 — Consulta regulatória local com evidências rastreáveis

**Status** — Aceito em Architecture Review. Incremento 1 aprovado em Code Review. Os incrementos 2 e 3 têm aceite próprio.

## Contexto

O Banco DUP precisa localizar evidências públicas sobre Opt-in, Opt-out e Agenda Online nas edições pertinentes. O [Agente de Financiamento](0014-agente-local-de-financiamento.md) utiliza uma ferramenta MCP financeira própria e mantém a decisão efetiva no código Java do Banco DUP. A consulta regulatória tem ciclo de atualização documental e disponibilidade independentes da simulação de desconto.

## Decisão

- Criar `duplicata-escritural-regulacao-mcp` como componente local sob demanda. O primeiro incremento disponibiliza uma CLI Java 21, com busca lexical sobre catálogo revisado e empacotado. A consulta carrega o catálogo completo em memória e funciona offline.
- Identificar cada ficha por ID, categoria da fonte, órgão, edição, data de consulta, vigência documentada quando conhecida, URL oficial, localizador e impressão digital da fonte quando obtida. Usar o SHA-256 do arquivo consultável para identificar a revisão do catálogo. Revisar uma edição candidata em diretório separado e ativá-la somente depois de validada, preservando a anterior para retorno.
- Tratar material externo como dados não confiáveis. A curadoria produz notas autorais, verifica os localizadores e registra as condições de reutilização. A CLI valida o catálogo e exibe referências como texto. O [guia da consulta](../consulta-regulatoria.md) registra a proveniência e o procedimento de atualização.
- Manter elegibilidade, limites, precificação, concentração e decisões financeiras no Java determinístico do Banco DUP. A trilha de consulta regulatória é informativa e independente da jornada financeira.

## Alternativas e consequências

A busca lexical cobre nomes, termos e artigos com custo local baixo e oferece a referência para avaliar o ganho semântico. A cobertura de paráfrases e de perguntas compostas é limitada. Embeddings locais sobre índice pequeno e reconstruível são a opção para evoluir a recuperação se os testes mostrarem ganho. Armazenamento vetorial dedicado e inferência hospedada aumentariam o custo operacional ou a dependência externa antes de haver necessidade medida.

Hospedar a consulta na API financeira acoplaria a atualização do corpus e os recursos da inferência ao Banco DUP. Um subprocesso MCP sob demanda permite uma ferramenta informativa separada na CLI do agente, ao custo de medir inicialização e memória adicionais.

## Incrementos

| Incremento | Escopo e aceite |
|---|---|
| 1. Catálogo e busca lexical | Consultar offline fichas do recorte inicial. Rastrear edição, vigência, hashes e localizadores. Verificar consultas por artigo e tópico, ausência de evidência, datas sem cobertura e rejeição de candidato inválido. |
| 2. Embeddings e síntese locais | Comparar recuperação lexical e híbrida em português, com ganho em paráfrases e preservação da recuperação por artigo. Validar o suporte das afirmações e a abstenção por evidência insuficiente. Medir RAM, paginação e latência em CPU com e sem os modelos carregados. A consulta por fichas permanece disponível quando a síntese estiver indisponível. |
| 3. Integração opcional com o agente | Validar uma ferramenta informativa `consultar_regulacao` sobre MCP `stdio`, com schemas, prazo e ciclo de vida do subprocesso. Isolar credenciais e manter documentos e sínteses fora do contexto que prepara chamadas financeiras. |

A inferência e os embeddings previstos usam CPU local, sem cobrança por chamada. A seleção de modelos depende de medição na estação. O diagnóstico anterior com o modelo de geração isolado está registrado no [ADR 0014](0014-agente-local-de-financiamento.md#avaliação-do-ollama-para-o-incremento-3).

## Evidências do incremento 1

O build e a instalação do módulo passaram em modo offline. A CLI instalada foi exercitada com o catálogo distribuído e os hashes de origem das oito fichas foram conferidos. Após a correção de cobertura temporal, a suíte focada aprovou **15 testes**, incluindo a distinção entre vigência documentada e intervalo verificado, além da rejeição de cobertura incompleta. O aceite de Code Review abrange a correção. CI e integração à `main` permanecem pendentes.

## Primeira etapa do incremento 2

A estratégia de recuperação complementar foi aprovada. A CLI mantém o lexical como caminho padrão e oferece busca vetorial local quando os termos não encontram fichas. O índice reconstruível vincula seus vetores ao catálogo e ao digest de `embeddinggemma:300m-qat-q4_0`. A seleção preserva a cobertura temporal e exige um limiar explícito para decidir entre apresentar fichas e abster-se.

A etapa foi aprovada em Code Review. O build e a instalação offline passaram com 23 testes aprovados, incluindo o contrato HTTP simulado de embeddings, a rejeição de índice incompatível e a preservação do índice anterior após falha de reconstrução. O aceite operacional depende da calibração do limiar, da comparação em português e das medições de RAM e latência com o modelo real. A síntese permanece planejada. [Execução e critérios](../consulta-regulatoria.md#recuperação-semântica-optativa)
