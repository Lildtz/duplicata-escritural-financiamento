# Evidências de observabilidade de IA

Capturas do Grafana 13.3.1 renderizadas no Chrome local 159.0.8154.113, com Prometheus e `promtool` 3.13.5. **Todos os recortes usam modelos simulados e dados fictícios.** As latências são as medidas nos ensaios locais. O custo em USD é a estimativa da fixture OpenAI sobre o uso simulado, com custo faturado zero.

A revisão de base é `cbe4ea977eb2b441b20a48e4de9d552f566e8e11`, com o diff local do incremento 3 e o dashboard `duplicata-observabilidade-ia` versão 1. Cada imagem vem de uma TSDB que recebeu um único snapshot OpenMetrics, sem scrapes. As imagens foram recapturadas em 23/12/2026 para padronizar os rótulos, reutilizando as mesmas TSDBs e janelas de consulta. O [guia de reprodução](../../observabilidade-ia.md) contém os comandos e seletores das três fixtures.

## Inferência e orçamento

O adapter executou quatro contagens e quatro gerações, acumulou 12.288 tokens de entrada e 40 de saída e estimou US$ 0,001556. Dois pedidos foram bloqueados pelo orçamento antes da contagem. O card de entrada apresenta o valor abreviado. Janela em 22/12/2026 UTC, de 22:11:33.242 a 22:12:33.242.

![O dashboard mostra oito tentativas, 40 tokens de saída, custo estimado de US$ 0,001556, dois bloqueios e as latências de contagem e geração.](ia-inferencia.png)

## Jornada MCP e decisões do usuário

Quatro interações produziram sucesso, cancelamento, abstenção e proposta rejeitada. A única confirmação levou a uma única chamada à ferramenta financeira por HTTPS. O RDE usou a fixture simulada e a confirmação foi fornecida pelo teste. Janela em 22/12/2026 UTC, de 22:11:52.756 a 22:12:52.756.

![O dashboard mostra uma confirmação, um cancelamento, uma abstenção e uma chamada MCP, além da duração média por etapa e dos quatro resultados.](ia-financeiro.png)

## Recuperação e síntese regulatória

As 22 consultas via stdio retornaram 12 evidências regulatórias no total, com média de 0,55 e máximo de uma por consulta. O recorte exercita busca lexical, busca semântica, síntese gerada e síntese indisponível, com evidências regulatórias preservadas na falha. Janela em 22/12/2026 UTC, de 22:11:37.577 a 22:12:37.577.

![O dashboard mostra 22 consultas, 12 evidências regulatórias recuperadas, os resultados das buscas lexical e semântica e a síntese gerada e indisponível.](ia-rag.png)

Na seção de inferência do replay regulatório, **Uso desconhecido** registra quatro tentativas sem contagem disponível. Os cards de tokens mostram **Sem dados**. Se o adapter reportar zero tokens, o card correspondente mostra zero. No replay OpenAI simulado, a consulta de uso desconhecido devolveu um vetor vazio.

![Quatro tentativas sem contagem de tokens no replay regulatório.](ia-rag-uso.png)

[Correlação sanitizada dos traces](correlacao.md)

## Validação

As três fixtures selecionadas passaram no Gradle offline. As 20 expressões do dashboard foram executadas com `promtool query instant` em cada replay. Os 60 vetores coincidiram com os retornos da API do Prometheus e da API do datasource provisionado do Grafana, inclusive quando a captura não continha a série. A consulta adicional de uso desconhecido foi validada separadamente nos dois replays de inferência. Os resultados, timestamps, versões e a impressão digital do JSON em UTF-8 com quebras LF estão em [validacao.json](validacao.json).

As fixtures foram executadas antes de iniciar os dois containers de replay. A execução usou um worker Gradle, heaps limitados a 384 MiB para Gradle e 320 MiB para testes, e limites Docker de 128 MiB para Prometheus e 256 MiB para Grafana na primeira execução, ampliados para 320 MiB no replay RAG. A estação indicou 1.398 MiB livres após a inicialização do Grafana de replay. Uma tentativa de captura RAG foi interrompida quando a memória livre caiu para 392 MiB. A captura foi retomada após recuperar a margem. As imagens foram recortadas para destacar a seção pertinente.
