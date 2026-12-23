# Adapter RDE do Banco DUP

A 5.4.7 disponibiliza `GatewayRde` no perfil `local`, ao lado de
`GatewayRegistradora`. `GatewayRdeHttp` chama a Signatária contratada
via `RestClient` e mapeia as respostas para tipos próprios do Banco DUP.
Cada operação faz uma chamada. A 5.4.8 compõe a jornada no serviço interno
`ServicoJornadaRde`.

| Capacidade | Consumo pelo Banco DUP |
| --- | --- |
| Opt-in e Opt-out | Informa Opt-in, lista os Opt-ins do Financiador filtrados pelo CNPJ completo do Sacador, consulta o processamento e solicita Opt-out pelo beneficiário. O resultado do Informe concluído fornece o `idOptIn` usado na Agenda. |
| Agenda Online | Solicita a Agenda e consulta o processamento, a listagem e o detalhe. A listagem permite correlacionar `idProcessamento` com `idAgenda`. O detalhe fornece `idCarteira`. |
| Carteira | Consulta o resumo e busca uma Duplicata por IUD de 20 dígitos, com filtro opcional de vencimento. A paginação começa em 1 e preserva os totais devolvidos em páginas vazias. |

[Contrato local de Opt-in e Opt-out](opt-in-rde.md) ·
[Contrato local da Agenda e Carteira](agenda-online.md#contrato-http-local)

## Jornada do Financiador

1. Informe o Opt-in e guarde o recibo. Acompanhe pelo `idProcessamento`.
   A conclusão do Informe fornece o `idOptIn`, ainda sujeito à manifestação
   do Sacador com sua própria credencial. Consulte o Opt-in exato na listagem
   filtrada pelo CNPJ completo do Sacador.
2. Após a manifestação, solicite a Agenda com o Opt-in original. Guarde o
   recibo e acompanhe até o estado terminal. A Signatária decide se a
   concessão permite a solicitação.
3. Com a Agenda concluída, busque pelo `idProcessamento` nas páginas da
   listagem e use o `idAgenda` da entrada disponível correspondente. O
   detalhe deve pertencer ao mesmo processamento e fornecer a Carteira
   do CNPJ completo esperado.
4. Consulte o resumo e a Duplicata pelo IUD informado pelo chamador.
   O resultado composto exige a mesma versão e referência temporal da
   fotografia. Cada leitura conserva seu próprio horário de consulta.
5. Quando solicitado, envie o Opt-out e acompanhe seu recibo separadamente.
   Confirme a correlação do resultado concluído com o Opt-in alvo.

Submissão e retomada são chamadas separadas. O chamador retém o recibo e
as referências entre chamadas. A retomada usa GET. O acompanhamento retorna
estado terminal, processamento não visível ou limite atingido. A busca
paginada distingue o fim da listagem do esgotamento do orçamento. Os limites
de consulta são dados pelo chamador. O prazo usa relógio monotônico e controla
o início das leituras, que continuam sujeitas aos timeouts HTTP. O teto conta
todas as leituras do avanço, inclusive páginas, detalhe, resumo e busca por IUD.
O intervalo se aplica entre estados pendentes. Uma falha de leitura mantém sua
classificação tipada. Uma leitura bloqueada ou a perda de correlação encerra a
composição sem retornar fotografia parcial.

### Consulta de múltiplos IUDs

`ServicoJornadaRde.consultarFotografiaPorIuds` recebe o recibo da Agenda,
o CNPJ completo do Sacador, os IUDs explícitos e os limites da jornada.
O lote aceita de 1 a 10 IUDs distintos de 20 dígitos ASCII, conforme o
formato local. Lotes inválidos retornam `PARAMETROS_INVALIDOS` antes de
qualquer consulta. O teto inicial limita a operação a dez leituras de
duplicata, uma por IUD, e uma de resumo. Cada leitura financeira pode percorrer
a fotografia sob autorização. O teto limita esse custo no piloto local
e deve ser revisto com dados de latência e tamanho das Carteiras.

A jornada localiza a Agenda pelo recibo e lê seu detalhe e o resumo uma vez.
Consulta cada IUD em sequência, na primeira página e sem filtro de
vencimento. Cada resposta deve ter a versão e a referência do resumo.
Itens encontrados devem corresponder ao IUD solicitado e a quantidade
encontrada deve caber na contagem da Carteira. A soma exata dos valores
de face encontrados deve ser menor ou igual ao nominal total do resumo.
Quando a quantidade encontrada coincide com a contagem da Carteira, a
soma deve ser igual ao total. A comparação usa `BigDecimal.compareTo`,
sem arredondamento, e divergências geram `RESPOSTA_INCOMPATIVEL`.
A Signatária revalida o Opt-in original em cada leitura protegida.

O retorno `ENCONTRADO` inclui o resumo e uma resposta por IUD, na ordem
de entrada. A busca vazia autorizada representa ausência na fotografia.
Cada resposta conserva seu metadado de consulta. A lista cobre os IUDs
informados. Um único orçamento conta todas as leituras, inclusive cada
página percorrida na listagem. A última leitura pode consumir a última
consulta disponível, desde que a composição termine antes do prazo.
O prazo monotônico impede iniciar novas leituras quando esgotado e descarta
o resultado se a chamada síncrona terminar no limite ou depois dele. Uma
leitura em trânsito continua sujeita aos timeouts HTTP existentes.
`LIMITE_ATINGIDO` sai sem fotografia. Falhas tipadas, inclusive `404`
protegido e resposta incompatível, encerram o lote sem resultado parcial.

A [seleção nominal por IUD](elegibilidade-duplicatas.md#seleção-nominal-de-múltiplos-iuds)
é consumidora interna da consulta em lote. A efetivação do Opt-out entre
dois GETs por IUD bloqueia a leitura seguinte com `RECURSO_NAO_ENCONTRADO`
e encerra a seleção sem resultado parcial. [Evidência vertical](roadmap.md#seleção-de-carteira-por-iud-na-agenda-online)

## Triagem nominal por IUD

No Banco DUP, `ServicoElegibilidadeRde` usa somente a leitura
`ServicoJornadaRde.consultarFotografia`. A chamada recebe o recibo
da Agenda, o CNPJ completo do Sacador, o IUD conhecido, o vencimento
opcional e o orçamento da jornada. O caso de uso é interno ao perfil
`local`. A avaliação usa a referência da fotografia e mantém os
horários de consulta e todas as medidas nos seus respectivos escopos.
[Regras e exemplo](elegibilidade-duplicatas.md#triagem-por-iud-na-agenda-online)

| Retorno | Significado |
| --- | --- |
| `ENCONTRADO` com avaliação | Fotografia consultada e IUD avaliado no recorte solicitado. |
| `ENCONTRADO` sem avaliação | Fotografia consultada com sucesso e busca autorizada sem item para o IUD e o filtro. |
| `NAO_ENCONTRADO`, `NAO_DISPONIVEL` ou `LIMITE_ATINGIDO` | Estado da jornada preservado, sem fotografia nem avaliação. |
| `FalhaRegistradora` | Falha tipada propagada. A composição é encerrada antes da avaliação. |

## Simulação de desconto por IUD

O bean interno `ServicoSimulacaoDescontoRde`, no perfil `local`, recebe o
recibo da Agenda, o CNPJ completo do Sacador, os IUDs explícitos, a taxa de
desconto mensal e o orçamento da jornada. Valida a taxa antes da consulta,
usa uma única leitura em lote e aplica a seleção nominal à fotografia obtida.
As exclusões e os motivos da seleção nominal integram o resultado.

| Resultado com fotografia encontrada | Composição |
| --- | --- |
| `Calculada` | Seleção com saldo positivo e efeitos comprovados em zero por IUD. Inclui encargo e antecipação por duplicata e no total, antes de tributos e tarifas. |
| `SemItens` | Seleção nominal resolvida sem itens elegíveis. |
| `Indeterminada` | Seleção nominal indeterminada ou evidência financeira insuficiente ou contraditória. Preserva os motivos por IUD. |
| `Impedida` | Saldo comprovado zero, principal sob efeitos positivo ou valor antecipado igual ou inferior a zero. Preserva os motivos por IUD. |

A avaliação usa somente medidas do próprio IUD. Uma indeterminação prevalece
quando o lote também apresenta impedimentos de política. Os resultados sem
cálculo preservam a seleção nominal, com ausência de linhas financeiras e total.
Os estados sem fotografia e as falhas tipadas da jornada seguem para o chamador.
[ADR 0012](adr/0012-simulacao-de-desconto-de-duplicatas.md)

### Simulação com IOF e tarifa

`simularComCustos` mantém o resultado da seleção e do desconto e acrescenta
os custos da operação quando o desconto foi calculado. A chamada recebe
`PremissasCustos` com o enquadramento fiscal explícito do Sacador e a tarifa
total informada ou desconhecida. Tarifa informada igual a zero é aceita.
A composição reaproveita o desconto da mesma leitura em lote e mantém os
estados e falhas da jornada.

`DESCONHECIDO_ENTRE_REGIMES_SUPORTADOS` exige que a operação pertença ao
recorte tributário, com incerteza apenas sobre a opção pelo Simples. Nesse
caso, aplica-se a diária geral acima de R$ 30.000,00. No limite ou abaixo dele,
o IOF fica indeterminado com `OPCAO_PELO_SIMPLES_DESCONHECIDA`. As premissas
`DESCONHECIDO` e `FORA_DO_RECORTE` produzem IOF indeterminado em qualquer valor,
com os motivos `ENQUADRAMENTO_DESCONHECIDO` e `ENQUADRAMENTO_FORA_DO_RECORTE`,
respectivamente.

O IOF calculado informa regra fiscal, data, base da operação, alíquotas e
componentes diário e adicional. Vigência fora do recorte produz IOF
indeterminado com `VIGENCIA_FISCAL_FORA_DO_RECORTE`. A saída distingue o
valor após IOF e antes de tarifa do líquido estimado. Este último só aparece
quando IOF e tarifa são conhecidos e a diferença é positiva.
[Decisão complementar do ADR 0012](adr/0012-simulacao-de-desconto-de-duplicatas.md#decisão-complementar-do-incremento-3--iof-e-tarifas)

O cenário vertical valida `simularComCustos` com a API e o Worker da
Signatária e PostgreSQL descartável. Confere uma leitura de cada IUD da
lista, os totais monetários e a falha tipada se o Opt-out for efetivado
durante o lote. [Cenário e valores do teste](roadmap.md#simulação-de-desconto-de-duplicatas-escriturais)

## Transporte e falhas

Os dois adapters usam a [configuração existente da Signatária](autorizacao-consulta.md#conexão-e-identidade-local).
O Bearer local identifica o Financiador provisionado. O destino vem da URL
base configurada e das rotas do contrato. Redirecionamentos estão desabilitados.
O adapter confere se o `Location` do recibo corresponde à rota relativa e ao
`idProcessamento` devolvido. As páginas seguintes usam parâmetros na mesma
origem configurada. A Signatária revalida o Opt-in original em cada leitura
protegida e mantém a mesma resposta para concessão sem efeito e recurso alheio
ou inexistente.

`202` confirma o recebimento do comando. A consulta do processamento informa
seu resultado. Em timeout, falha de transporte, resposta incompatível ou erro
remoto ao enviar um comando, `FalhaRegistradora` sinaliza resultado
indeterminado. Apenas `400`, `401`, `403`, `404` e `406`, além de
`415` nos comandos POST com JSON, confirmam rejeição síncrona. Outros
códigos 4xx deixam o resultado do comando indeterminado. O adapter executa
uma tentativa por chamada de comando. O HTTP `503`
indica indisponibilidade e o `500` indica erro remoto. A falha omite corpo,
credenciais e detalhes da requisição. A telemetria do cliente usa a rota
parametrizada e exclui a URL expandida. Um `200` vazio válido é representado
no retorno da consulta. [ADR 0009](adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md)

## Fotografia e limites

O adapter preserva a referência temporal, a versão da fotografia e os totais
nas bases da Carteira, da Unidade e da Duplicata. Valores chegam como
`BigDecimal` em reais, com centavos exatos. Somente medidas comprovadas
carregam valor, inclusive zero quando comprovado. Medidas desconhecidas ou
contraditórias preservam o estado. Uma fotografia `LEGADA` aceita somente
medidas `DESCONHECIDO` na Carteira, na Unidade e na Duplicata. Outras
variantes nessa versão são tratadas como resposta incompatível.
A consulta é evidência da fotografia
simulada. As decisões financeiras pertencem ao Banco DUP e usam Java
determinístico. [Fotografia financeira](agenda-online.md#fotografia-financeira) ·
[ADR 0008](adr/0008-imutabilidade-da-fotografia-financeira-da-agenda.md)
