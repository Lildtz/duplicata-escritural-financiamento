# ADR 0021 — Planejamento inteligente de financiamento

**Status** — Integrado à `main` pelo PR #70. Os três incrementos foram aprovados em Code Review e os dois P2 do incremento 3 foram encerrados. CI pós-merge e publicação no GHCR concluídas. Ensaios do planejador com modelos reais pendentes.

## Contexto e decisão

O usuário informa quanto precisa receber e quais condições a carteira deve atender. O Banco DUP compõe uma operação simulada a partir de uma única fotografia autorizada de Agenda e de 1 a 10 IUDs explícitos. A meta é o líquido estimado mínimo em BRL após desconto, IOF e tarifa. As restrições opcionais são concentração nominal máxima por Sacado e vencimento máximo individual em dias corridos.

O planejamento é síncrono e transitório no Banco DUP. A Signatária mantém a autoridade sobre a fotografia e revalida o Opt-in original ativo e vigente em cada leitura protegida. O Banco DUP usa o recorte já autorizado, via jornada RDE, com os CNPJs completos e a data comercial da fotografia em `America/Sao_Paulo`. Os resultados têm finalidade de simulação histórica. Disponibilidade jurídica atual, exposição contratada, precificação, limites de crédito e contratação exigem decisões e evidências próprias. A enumeração integral da Carteira depende de contrato que comprove cobertura. [ADR 0008](0008-imutabilidade-da-fotografia-financeira-da-agenda.md) · [ADR 0009](0009-contrato-rde-local-e-limites-de-interoperabilidade.md) · [Roadmap](../roadmap.md#evoluções-previstas)

## Estratégia e alternativas

| Alternativa | Trade-off |
| --- | --- |
| Seleção pelo agente ou por ordenação gulosa | Reaproveita a chamada de simulação, mas pode perder carteiras viáveis. A concentração muda com o denominador e os custos dependem do conjunto. |
| **Busca exaustiva sobre os IUDs informados** | Compara até 1.023 combinações com custo limitado e uma única leitura em lote. A conclusão cobre os IUDs solicitados na fotografia. |
| Solver, enumeração integral ou execução assíncrona | Exigem, respectivamente, objetivos ou volumes que justifiquem outra técnica, contrato de cobertura e necessidade operacional demonstrada. |

`ServicoPlanejamentoFinanciamento` usa `ServicoJornadaRde.consultarFotografiaPorIuds` e a seleção nominal sobre a fotografia correlacionada. Reutiliza a elegibilidade da 5.1, a avaliação de evidências financeiras da simulação RDE, `AnalisadorConcentracaoSacado`, `MotorSimulacaoDescontoDuplicatas` e `CalculoCustosDesconto`. As fórmulas, o arredondamento e o comportamento da simulação existente são preservados. O lote mantém o teto de 15 leituras em 15 segundos, com páginas de até 25 itens. O prazo também é verificado ao final da composição, descartando o resultado tardio. [Contrato RDE local](../adapter-rde-banco-dup.md#consulta-de-múltiplos-iuds) · [ADR 0012](0012-simulacao-de-desconto-de-duplicatas.md)

Cada combinação contém Duplicatas inteiras e constitui uma única operação. A concentração agrupa por CNPJ completo do Sacado e usa como denominador o nominal da composição. A comparação com o teto usa totais exatos por multiplicação cruzada. O percentual arredondado serve à apresentação. O desconto usa o saldo remanescente de cada IUD com evidência financeira suficiente. IOF e tarifa são calculados para a operação inteira. O piloto exige taxa explícita, enquadramento fiscal conhecido entre os dois regimes implementados e tarifa explícita, inclusive zero. Java escolhe, entre as composições que atingem a meta e cumprem as restrições, a de menor excedente, depois a de menos Duplicatas e, por fim, a primeira lista de IUDs em ordem lexicográfica.

Ausência em busca autorizada, inelegibilidade, prazo excedido ou impedimento financeiro comprovado produzem exclusão com motivo. Indeterminação nominal mantém a precedência da seleção existente. Evidência financeira insuficiente ou contraditória em candidata elegível dentro do prazo, ou IOF indeterminado em combinação admissível, encerra o planejamento como indeterminado. Essa regra conservadora pode deixar de apresentar uma composição calculável. Se o melhor líquido que respeita os tetos ficar abaixo da meta, a insuficiência informa a melhor composição e quanto faltou, como diagnóstico do recorte. Os casos sem composição admissível não exibem diagnóstico monetário. Falhas da jornada seguem tipadas e encerram a operação sem resultado parcial.

### Prazo máximo individual e prazo médio ponderado

O prazo máximo individual limita o vencimento de cada Duplicata a um número inclusivo de dias corridos desde a data comercial da fotografia. É a restrição do piloto, exibida como **Vencimento máximo por Duplicata**. O painel exibe o maior prazo observado na composição.

O prazo médio ponderado descreve a carteira agregada. Para eventual caso de uso de prazo do principal simulado, propõe-se ponderar cada prazo pelo saldo remanescente. Com 90% do saldo a 10 dias e 10% a 90 dias, a média é de 18 dias e um vencimento continua a 90 dias. Uma solicitação de prazo médio exige esclarecimento antes da confirmação na CLI. Uma restrição de média depende de caso de uso e base de ponderação aprovados.

## Evolução do MCP e da CLI

O incremento 2 disponibiliza duas ferramentas de leitura no mesmo servidor MCP HTTPS local.

| Ferramenta | Escopo | Compatibilidade |
| --- | --- | --- |
| `simular_desconto_duplicatas` | `financiamento.simular_desconto` | Preserva nome, schemas, premissas, estados e erros. Um token com o escopo original continua suficiente. |
| `planejar_financiamento` | `financiamento.planejar_financiamento` | Schema próprio com referência provisionada, IUDs, valor-alvo líquido em BRL, taxa mensal como fração, regime de IOF, tarifa e tetos opcionais. Decimais em strings. Resposta estruturada com `ATENDIDO`, `INSUFICIENTE_NO_RECORTE` ou `INDETERMINADO`. Falhas usam `isError` e código sanitizado. |

O transporte aceita token válido com pelo menos um dos escopos. `tools/list` publica somente ferramentas permitidas. `tools/call` verifica o escopo da ferramenta mesmo em chamada direta. O Banco DUP resolve o vínculo provisionado de emissor e sujeito com o Financiador e a Agenda. Os argumentos rejeitam identidades, recibos e orçamentos. Falha de escopo ou de vínculo termina antes da RDE. Preservar `AGENDA_INACESSIVEL` para Agenda inexistente, alheia ou revogada e a revalidação do Opt-in nas leituras protegidas.

A descoberta aceita apenas nomes conhecidos e rejeita ferramentas desconhecidas ou duplicadas, inclusive duplicatas com schemas idênticos. A CLI valida os schemas descobertos contra os contratos locais, seleciona a ferramenta esperada pelo nome e preserva a exigência de uma única proposta por pedido. Mesmo com ambos os escopos, confirma uma proposta imutável, executa uma chamada e valida a resposta estruturada. Ausência ou ambiguidade de premissa exige esclarecimento com zero chamadas MCP. O agente interpreta o pedido e apresenta os resultados calculados em Java. O aceite usa modelos simulados. Ensaios reais seguem as autorizações, o isolamento e os orçamentos vigentes. [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) · [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md) · [ADR 0018](0018-ai-evals-reproduziveis.md) · [ADR 0020](0020-seguranca-e-guardrails-de-ia.md)

A descoberta OAuth anuncia ambos os escopos em `scopes_supported`. O
desafio HTTP conserva o escopo original anunciado para clientes de simulação.
Um token válido sem escopo aceito recebe `403`. Uma chamada direta à
ferramenta com o escopo da outra recebe `isError` e `ESCOPO_INSUFICIENTE`.

O planejamento devolve premissas, fotografia, IUDs solicitados, contagens
do recorte e exclusões. A composição detalha valores por IUD, concentração
por CNPJ completo do Sacado, maior prazo individual, desconto, IOF, tarifa
e líquido. A insuficiência apresenta a melhor composição admissível e
a diferença para a meta em `diagnostico`, quando calculáveis. Indeterminação
apresenta os motivos sem composição monetária. Falhas contêm somente
estado, código e mensagem sanitizada.

## Incrementos e aceite

| Incremento | Critérios |
| --- | --- |
| **1. Caso de uso Java** | Compilar o Banco DUP. Verificar alvo, desempate, permutação, teto de dez IUDs, prazo inclusivo, concentração exata, IOF por operação, insuficiência, indeterminação, falhas sem resultado parcial e regressões da simulação. Preparar fixtures fictícias reutilizáveis para o relatório. |
| **2. MCP e integração vertical** | Verificar descoberta e invocação para tokens com cada escopo, ambos e nenhum, além de compatibilidade da simulação. Exercitar vínculo alheio, expiração, Opt-out durante o lote, fotografia incompatível, indisponibilidade, prazo e saturação via HTTPS e Signatária com PostgreSQL descartável. Conferir chamadas RDE e ausência de resultado parcial. |
| **3. CLI e evidências de negócio** | Verificar equivalência entre pedido natural e estruturado com modelo simulado, descoberta com ferramentas desconhecidas ou duplicadas, validação de schemas, confirmação, abstenção, cancelamento e resposta adulterada. Reutilizar correlação e métricas com motivos finitos e sem conteúdo financeiro, credenciais ou identificadores de negócio. Gerar e versionar as evidências visuais. |

### Verificação local do incremento 1

Com `CI=true`, o comando `gradlew.bat --offline :duplicata-escritural-financiamento-api:build`
passou com 716 testes, incluindo a regressão vertical existente da Signatária.
Após o ajuste final das fixtures, a rodada focada do módulo passou com 124 testes,
incluindo 14 do planejador. Para executar os cenários fictícios de planejamento,
use `gradlew.bat --offline :duplicata-escritural-financiamento-api:test --tests '*ServicoPlanejamentoFinanciamentoTests'`.

### Verificação local do incremento 2

A suíte focada do Banco DUP executou offline 97 testes com `CI=true`,
incluindo 43 regressões HTTPS, 19 verificações de configuração MCP e
dois casos verticais com API e Worker da Signatária e PostgreSQL
descartável. A descoberta retornou a ferramenta de cada escopo e ambas
para o token combinado. Recusas por escopo ou vínculo tiveram zero
leituras RDE. A simulação com o escopo original manteve os schemas e
passou na regressão da CLI existente.

No cenário vertical de planejamento, seis GETs produziram líquido de
R$ 382,38 para uma meta de R$ 380,00. A terceira Duplicata da Carteira,
fora da lista, ficou fora da composição. Após o Opt-out durante o lote,
o segundo GET por IUD retornou `404`, o terceiro foi suprimido, e o MCP
retornou `AGENDA_INACESSIVEL` sem composição. A fixture também verificou
saturação concorrente com `503` e descarte de resultados no prazo limite.

### Respostas fictícias para as evidências visuais

A fixture HTTPS verifica o schema, a equivalência com o conteúdo textual
e as asserções de negócio antes de exportar o `structuredContent` de cinco
cenários. Os arquivos `planejamento-*.json` cobrem objetivo atingido,
insuficiência, concentração excedida, indeterminação e consulta bloqueada.
A captura bloqueada usa uma recusa RDE simulada. A fixture vertical
verifica a efetivação do Opt-out na Signatária.

A reprodução parte da raiz com Java 21 e usa as dependências em cache. [Comandos e asserções por cenário](../evidencias/planejamento-financiamento/README.md#reprodução)

### Verificação local do incremento 3

A CLI oferece `--planejar` para um pedido independente em texto ou JSON. O texto recebe a definição local da ferramenta e admite uma única proposta. O JSON passa direto à validação de entrada. A abstenção e a entrada rejeitada encerram o pedido antes de abrir a descoberta. A confirmação exibe a proposta imutável, incluindo objetivo, custos e tetos. A CLI publica somente a resposta estruturada após conferir estado, premissas, recorte e consistência da composição. O cálculo da composição permanece no Banco DUP.

A fixture de negócio confere a equivalência do pedido natural e JSON para os mesmos argumentos, inclusive com o catálogo dos dois escopos. Os outros cenários também passam pela CLI com JSON. O bootJAR e 248 testes focados passaram offline com modelos simulados. A regressão cobre cancelamento, abstenção, proposta múltipla, alteração de schema ou catálogo e adulteração do resultado. O adapter de provedor simulado confirma a exigência de consentimento e a correspondência entre a ferramenta esperada e a devolvida. [Guia da CLI](../agente-financiamento.md#planejamento-de-financiamento) · [Evidências de execução](../evidencias/planejamento-financiamento/README.md)

### Encerramento dos P2 e aceite técnico

A interpretação e a descoberta MCP compartilham o orçamento de 30 segundos. A inicialização e a listagem usam o tempo restante. A CLI rejeita motivos de insuficiência incompatíveis com as premissas confirmadas e com as evidências do recorte.

A regressão final aprovou 173 testes focados offline com modelos simulados. As cinco respostas HTTPS mantiveram o mesmo conteúdo estruturado e as capturas foram reutilizadas. O incremento 3 foi aprovado em Code Review e conclui a entrega técnica do ADR.

## Integração e publicação

O [PR #70](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/70) integrou os três incrementos à `main` no merge `f32fa71c0ea2df4b6cbb7fc61e1548ee6a47a0d1`. O check **Build e testes** passou na CI pós-merge e a publicação das três imagens no GHCR foi concluída para a mesma revisão. O deployment remoto permanece postergado. [Registro de Continuous Delivery](../continuous-delivery.md#publicação-no-merge-do-adr-0021)

O aceite técnico do planejador usa modelos simulados. Os ensaios com modelos reais para planejamento permanecem pendentes. O roteiro financeiro com Ollama, o limite da janela e a validação regulatória com modelos reais seguem como pendências próprias do ADR 0018. Ensaios futuros priorizam Ollama local. O uso de OpenAI exige autorização explícita, dados fictícios e orçamento prévio de chamadas, tokens e custo. [Aceite operacional e política de custo](0018-ai-evals-reproduziveis.md#aceite-operacional)

## Painel visual de negócio

O gerador local renderiza um **relatório HTML estático** a partir das respostas estruturadas retornadas pelas fixtures fictícias. Os valores esperados ficam nas asserções. Indicadores, gráficos e tabelas usam os resultados retornados. A reprodução exige a aprovação da fixture antes da renderização.

O painel apresenta o valor solicitado, o líquido estimado e a diferença para o objetivo. Discrimina saldo remanescente, desconto, IOF e tarifa. Exibe barras de concentração nominal em reais e em percentual por Sacado, com o teto visível quando informado e o denominador identificado. A tabela mostra IUD fictício, Sacado, vencimento, prazo, nominal, saldo e antecipação por Duplicata. O quadro de restrições associa o valor observado ao limite e mostra **Atendida**, **Excedida** ou **Sem limite informado**. A data da fotografia e as contagens de IUDs solicitados, encontrados e selecionados contextualizam a cobertura.

As capturas distinguem objetivo atingido, valor insuficiente entre as Duplicatas consultadas, nenhuma composição admissível, dados insuficientes para concluir e consulta bloqueada. O cenário de insuficiência exibe a melhor composição admissível e a diferença para a meta quando calculáveis. A indeterminação e o bloqueio apresentam o motivo com os indicadores financeiros indisponíveis omitidos. Os rótulos e os valores são legíveis independentemente das cores.

`PlanejamentoFixture` prepara a fotografia fictícia com quatro IUDs solicitados e um IUD adicional fora do lote. O sucesso inclui ainda um quinto IUD solicitado para evidenciar a exclusão por vencimento. Esse cenário verifica R$ 387,50 de líquido para uma meta de R$ 380,00, com participações de 50%, 25% e 25%. A insuficiência verifica R$ 486,87 admissíveis para uma meta de R$ 800,00, com diferença de R$ 313,13. O teto de 40%, a evidência desconhecida e a falha de leitura após o primeiro IUD completam os cenários.

Os PNGs e o guia de reprodução estão em `docs/evidencias/planejamento-financiamento/`. O README usa a captura do objetivo atingido com legenda de cobertura. A proposta de atualização da Wiki inclui as cinco capturas em **Capacidades e contratos** e referências nas páginas **Arquitetura** e **Estado e roadmap**. A publicação aguarda autorização própria. O Grafana segue como evidência operacional agregada. [Capturas e reprodução](../evidencias/planejamento-financiamento/README.md) · [Replay dos guardrails](../evidencias/guardrails/consolidacao.md)
