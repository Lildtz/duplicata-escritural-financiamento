# ADR 0016 — Consulta regulatória local com evidências rastreáveis

**Status** — Aceito em Architecture Review. Os três incrementos foram aprovados em Code Review e integrados à `main` pelo PR #60. Aceite operacional com modelos reais pendente.

## Contexto

O Banco DUP precisa localizar evidências públicas sobre Opt-in, Opt-out e Agenda Online nas edições pertinentes. O [Agente de Financiamento](0014-agente-local-de-financiamento.md) utiliza uma ferramenta MCP financeira própria e mantém a decisão efetiva no código Java do Banco DUP. A consulta regulatória tem ciclo de atualização documental e disponibilidade independentes da simulação de desconto.

## Decisão

- Criar `duplicata-escritural-regulacao-mcp` como componente local sob demanda. O primeiro incremento disponibiliza uma CLI Java 21, com busca lexical sobre catálogo revisado e empacotado. A consulta carrega o catálogo completo em memória e funciona offline.
- Identificar cada evidência regulatória por ID, categoria da fonte, órgão, edição, data de consulta, vigência documentada quando conhecida, URL oficial, localizador e impressão digital da fonte quando obtida. Usar o SHA-256 do arquivo consultável para identificar a revisão do catálogo. Revisar uma edição candidata em diretório separado e ativá-la somente depois de validada, preservando a anterior para retorno.
- Tratar material externo como dados não confiáveis. A curadoria produz notas autorais, verifica os localizadores e registra as condições de reutilização. A CLI valida o catálogo e exibe referências como texto. O [guia da consulta](../consulta-regulatoria.md) registra a proveniência e o procedimento de atualização.
- Manter elegibilidade, limites, precificação, concentração e decisões financeiras no Java determinístico do Banco DUP. A trilha de consulta regulatória é informativa e independente da jornada financeira.

## Alternativas e consequências

A busca lexical cobre nomes, termos e artigos com custo local baixo e oferece a referência para avaliar o ganho semântico. A cobertura de paráfrases e de perguntas compostas é limitada. Embeddings locais sobre índice pequeno e reconstruível são a opção para evoluir a recuperação se os testes mostrarem ganho. Armazenamento vetorial dedicado e inferência hospedada aumentariam o custo operacional ou a dependência externa antes de haver necessidade medida.

Hospedar a consulta na API financeira acoplaria a atualização do corpus e os recursos da inferência ao Banco DUP. Um subprocesso MCP sob demanda permite uma ferramenta informativa separada na CLI do agente, ao custo de medir inicialização e memória adicionais.

## Incrementos

| Incremento | Escopo e aceite |
|---|---|
| 1. Catálogo e busca lexical | Consultar offline evidências regulatórias do recorte inicial. Rastrear edição, vigência, hashes e localizadores. Verificar consultas por artigo e tópico, ausência de evidência, datas sem cobertura e rejeição de candidato inválido. |
| 2. Embeddings e síntese locais | Comparar a busca lexical com e sem o complemento semântico em português, com ganho em paráfrases e preservação da recuperação por artigo. Validar o suporte das afirmações e a abstenção por evidência insuficiente. Medir RAM, paginação e latência em CPU com e sem os modelos carregados. A consulta por evidências regulatórias permanece disponível quando a síntese estiver indisponível. |
| 3. Integração opcional com o agente | Validar uma ferramenta informativa `consultar_regulacao` sobre MCP `stdio`, com schemas, prazo e ciclo de vida do subprocesso. Isolar credenciais e manter documentos e sínteses fora do contexto que prepara chamadas financeiras. |

A inferência e os embeddings previstos usam CPU local, sem cobrança por chamada. A seleção de modelos depende de medição na estação. O diagnóstico anterior com o modelo de geração isolado está registrado no [ADR 0014](0014-agente-local-de-financiamento.md#avaliação-do-ollama-para-o-incremento-3).

## Evidências do incremento 1

O build e a instalação do módulo passaram em modo offline. A CLI instalada foi exercitada com o catálogo distribuído e os hashes de origem das oito evidências regulatórias foram conferidos. Após a correção de cobertura temporal, a suíte focada aprovou **15 testes**, incluindo a distinção entre vigência documentada e intervalo verificado, além da rejeição de cobertura incompleta. O aceite de Code Review abrange a correção. CI e integração à `main` permanecem pendentes.

## Primeira etapa do incremento 2

A estratégia de recuperação complementar foi aprovada. A CLI mantém o lexical como caminho padrão e oferece busca vetorial local quando os termos não encontram evidências regulatórias. O índice reconstruível vincula seus vetores ao catálogo e ao digest de `embeddinggemma:300m-qat-q4_0`. A seleção preserva a cobertura temporal e exige um limiar explícito para decidir entre apresentar evidências regulatórias e abster-se.

A etapa foi aprovada em Code Review. O build e a instalação offline passaram com 23 testes aprovados, incluindo o contrato HTTP simulado de embeddings, a rejeição de índice incompatível e a preservação do índice anterior após falha de reconstrução. O aceite operacional depende da calibração do limiar, da comparação em português e das medições de RAM e latência com o modelo real. [Execução e critérios](../consulta-regulatoria.md#busca-semântica-optativa)

## Segunda etapa do incremento 2

A síntese optativa foi aprovada em Code Review. A CLI usa `qwen2.5:1.5b` no Ollama local em CPU e compartilha o prazo de 30 s com a recuperação. A síntese recebe apenas as evidências regulatórias selecionadas e valida os IDs das afirmações contra esse contexto. O catálogo fornece as referências exibidas. A CLI preserva as evidências regulatórias quando a síntese se abstém, falha ou é rejeitada.

O contexto limitado distingue vigência documentada de cobertura temporal verificada e orienta a abstenção quando a data não tem cobertura. A validação estrutural exige afirmações em objetos JSON, textos e IDs em strings e referências às evidências regulatórias enviadas. A avaliação do suporte factual permanece parte do aceite operacional.

O build e a instalação offline do módulo passaram com 40 testes. A suíte usou HTTP simulado para verificar conteúdo instrucional em evidência regulatória, referências inválidas, falhas sem reenvio e o prazo compartilhado até a leitura do corpo da resposta. O aceite operacional está pendente. Deve verificar o suporte das afirmações em português, a abstenção, a execução sequencial e os limites de RAM, paginação e latência com modelos reais. [Execução local](../consulta-regulatoria.md#síntese-contextualizada-optativa)

Após as correções de Code Review, passaram 24 testes focados da síntese com HTTP simulado. As regressões verificaram o envio separado de vigência e cobertura, a rejeição de tipos JSON incompatíveis e a preservação das evidências regulatórias quando o contexto excede o limite.

## Primeira etapa do incremento 3

O subprocesso local expõe `consultar_regulacao` por MCP `stdio` com o SDK Java 2.1.1 já adotado. A CLI e a ferramenta usam a mesma recuperação e síntese. O contrato estruturado conserva a cobertura temporal, a abstenção e as referências verificáveis. O catálogo, o índice e o limiar são escolhidos na inicialização. A ferramenta admite uma consulta por vez com o orçamento compartilhado de 30 s e mantém stdout exclusivo do protocolo.

A etapa foi aprovada em Code Review. O build e a instalação offline do módulo passaram com 50 testes. Os testes de transporte iniciaram um subprocesso stdio real e verificaram a negociação, os schemas, a abstenção temporal, a recuperação e a síntese com Ollama simulado, além do encerramento por EOF e do uso exclusivo de stdout pelo protocolo. A distribuição instalada no Windows também foi verificada com uma consulta lexical por MCP e encerramento por EOF. [Execução e contrato](../consulta-regulatoria.md#servidor-mcp-stdio)

## Segunda etapa do incremento 3

O Agente de Financiamento oferece uma invocação explícita por `--regulacao`. A CLI inicia uma JVM com a distribuição regulatória instalada para uma única consulta por MCP stdio. A negociação, a descoberta e a chamada compartilham um prazo do cliente. O processo recebe um ambiente mínimo e a sessão financeira só é configurada no modo de simulação. As evidências regulatórias, a cobertura temporal e a síntese são devolvidas como resultado estruturado após validação do schema. [Execução pelo agente](../agente-financiamento.md#consulta-regulatória)

A etapa foi aprovada em Code Review e conclui a implementação técnica da capacidade. Os builds offline passaram com 26 testes no agente e 50 no servidor. As suítes cobriram o subprocesso stdio real, rastreabilidade, abstenção temporal, rejeição de argumentos inválidos, encerramento por prazo e regressões financeiras com modelos simulados. A suíte do servidor também verificou recuperação e síntese com Ollama simulado. A execução do JAR do agente contra a distribuição instalada retornou a abstenção temporal mesmo com um provedor financeiro inválido configurado.

O aceite operacional com modelos reais permanece pendente. Inclui calibração da busca semântica e comparação em português, avaliação do suporte factual e da abstenção da síntese, além de medições de RAM, paginação e latência em CPU.

## Encerramento da entrega

O [PR #60](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/60) integrou os cinco commits dos três incrementos pelo merge `16df3a5cd4e8ec4475b1f8f9182334f0ccd6668e`. O check **Build e testes** da CI pós-merge foi aprovado e a publicação no GHCR foi concluída para a revisão de merge. A publicação abrange as imagens da API do Banco DUP, da API da Signatária e do Worker da Signatária. A CLI do agente e o servidor regulatório têm distribuição local. [Registro de entrega contínua](../continuous-delivery.md#entrega-da-consulta-regulatória)

O encerramento técnico cobre a consulta lexical, a busca semântica e a síntese optativas, o contrato MCP stdio e a integração isolada no agente. O aceite operacional com modelos reais segue os critérios do guia. [Recuperação e calibração](../consulta-regulatoria.md#busca-semântica-optativa) · [Avaliação da síntese](../consulta-regulatoria.md#síntese-contextualizada-optativa)
