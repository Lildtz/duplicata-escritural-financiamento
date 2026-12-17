# ADR 0012 — Simulação de desconto de duplicatas escriturais

**Status:** Aceito em Architecture Review e implementado em quatro incrementos integrados à `main`.

**Data:** 2026-12-17

## Contexto

A seleção RDE do Banco DUP identifica duplicatas elegíveis pelo nominal e pelo
vencimento em uma fotografia autorizada. O desconto de duplicatas escriturais
é uma operação de crédito de antecipação com transferência definitiva e
coobrigação. Na simulação, o Banco DUP estima o encargo do crédito deduzido da
antecipação ao Sacador. O saldo a vencer representa a obrigação do Sacado no
cenário. Em uma operação real, o pagamento segue para o titular ou beneficiário
conforme o arranjo de liquidação aplicável.
[Resolução BCB 339/2023, arts. 2º, IV, e 10][bcb-339] ·
[Lei 5.474/1968, arts. 9º–10][lei-5474]

## Alternativas

| Regime | Valor antecipado antes de tributos e tarifas | Consequência |
| --- | --- | --- |
| Comercial simples | `S × (1 − i × t)` | Aplica taxa de desconto linear ao saldo a vencer e permite arredondamento monetário direto com aritmética decimal. |
| Racional simples | `S ÷ (1 + i × t)` | Expressa juros simples sobre o capital liberado. Para a mesma taxa positiva e prazo, antecipa mais que o comercial simples quando ambos são aplicáveis. |
| Racional composto | `S ÷ (1 + i)^t` | Expressa juros efetivos sobre o capital liberado, com equivalência entre períodos. Frações de período exigem convenção de precisão para a potência. |

`S` é o saldo remanescente a vencer, `i` é a taxa decimal por período e `t`
é o prazo em períodos. A mesma cotação numérica tem significado distinto
em cada fórmula. O Documento 3050 explicita as fórmulas comercial simples e
racional composta no contexto do reporte estatístico de crédito. O comercial
simples também aparece em material bancário de desconto de duplicatas, com
referência pública ao cálculo linear com divisor 30. As fontes sustentam a
representatividade do regime e deixam indeterminada sua prevalência por
volume contratado.
[BCB, Documento 3050, v1.22 de 31/07/2025, § 6.1, pp. 14–15][bcb-3050] ·
[Daniele Banco, desconto de duplicatas][daniele] ·
[Congresso Brasileiro de Custos, 2009, § 2.1.1][cbc]

## Decisão

Adotar o **desconto comercial simples**. A taxa de desconto prefixada ao mês
e o prazo em dias corridos dividido por 30 substituem a convenção anual
ACT/365 Fixed da proposta inicial. O regime reproduz uma convenção bancária
documentada e mantém o cálculo por IUD verificável em Java determinístico.
O incremento 1 contém um único motor no módulo de financiamento, com
entradas e resultados próprios do Banco DUP.

### Convenções experimentais do Banco DUP

- **Base.** Usar o `saldoRemanescente` comprovado e positivo em BRL, com
  `principalSobEfeitos` comprovado em zero para o IUD na mesma fotografia.
  O valor de face serve à triagem nominal. As medidas de Unidade e Carteira
  permanecem no próprio escopo. Principal pago e comprometimento têm medidas
  próprias e ficam fora das deduções do motor. Zero sob efeitos é uma medida
  monetária da fotografia. A situação jurídica atual requer evidência própria.
- **Taxa.** A entrada é a taxa de desconto mensal comum ao cenário, como
  fração decimal não negativa. `0,02` representa 2% por 30 dias. A taxa é uma
  premissa da simulação. Sua escolha comercial cabe à precificação. A forma
  anual nominal proporcional seria `12 × i`, em base de 360 dias.
- **Prazo.** A data de antecipação do cenário RDE será a data comercial da
  referência da fotografia em `America/Sao_Paulo`. O motor recebe essa data
  explicitamente e conta dias corridos até o vencimento registrado, com início
  inclusivo, fim exclusivo e prazo positivo. A data final continua sendo o
  vencimento registrado em fim de semana ou feriado. Ajustes por expediente
  bancário, como o descrito nas condições públicas do Itaú, dependem de
  regra contratual e calendário próprios. [Itaú, cláusulas 4.2–4.3][itau]
- **Cálculo.** `encargoFinanceiro = S × taxaDescontoMensal × diasCorridos ÷ 30`.
  Exigir centavos exatos no saldo, preservar a precisão decimal da taxa e
  arredondar o encargo uma vez por IUD, com duas casas e `HALF_UP`. Subtrair o
  encargo arredondado de `S` para obter o valor antecipado antes de tributos e
  tarifas. Exigir valor antecipado positivo em cada linha, ordenar por
  vencimento e IUD e somar as linhas em centavos. Cada IUD entra uma única vez.
- **Taxa efetiva e CET.** A taxa efetiva do prazo mede o encargo financeiro
  sobre o valor antecipado antes de tributos e tarifas, equivalente a `S ÷ A − 1`
  neste fluxo único, com `A` representando esse valor antecipado. O CET considera
  os fluxos e demais custos aplicáveis no âmbito da Resolução CMN 4.881/2020.
  O motor retorna a taxa de desconto informada, o saldo, o encargo e a antecipação
  antes de tributos e tarifas. O motor entrega apenas os valores do desconto.
  [Resolução CMN 4.881/2020, arts. 1º e 3º–4º][cmn-4881] ·
  [Decreto 6.306/2007, art. 7º, II e § 4º][iof]

Com saldo de R$ 10.000,00 e taxa de 2% a.m., 45 dias corridos resultam em
R$ 300,00 de encargo e R$ 9.700,00 de antecipação antes de tributos e tarifas.
Em 90 dias, os valores são R$ 600,00 e R$ 9.400,00. O saldo a vencer no
cenário permanece R$ 10.000,00 nos dois casos.

## Fronteiras e evolução

O motor recebe saldos previamente validados. A composição interna no perfil
`local` usa uma leitura em lote pela jornada RDE e aplica a seleção nominal
à fotografia obtida, preservando o recorte por IUD, a referência da fotografia e a
revalidação do Opt-in pela Signatária. O `MotorDisponibilidade` e os modelos
de evidência permanecem na Signatária. O Banco DUP consome as medidas do
contrato HTTP local com modelos próprios.

Na composição, ausência ou inelegibilidade nominal gera exclusão explícita.
Fotografia legada, insuficiência de medida indispensável ou contradição no item
selecionado impedem o total, com motivo por IUD. Saldo zero ou principal
sob efeitos positivo impedem a simulação do lote pela política inicial.
Desconhecimento de `principalPago` ou `principalComprometido`, isoladamente,
é tolerável quando saldo e conjunto dos efeitos estão comprovados. A falha
da jornada encerra a composição antes do cálculo. A seleção nominal e a
concentração conservam a semântica existente.

O cálculo é transitório e histórico. Precificação, limites, aprovação e
contratação têm decisões próprias. Uma eventual ferramenta MCP adaptará
o caso de uso de aplicação após sua validação.
[Contrato interno da simulação RDE](../adapter-rde-banco-dup.md#simulação-de-desconto-por-iud) ·
[ADR 0005](0005-independencia-institucional-e-mensageria-interna.md) ·
[ADR 0008](0008-imutabilidade-da-fotografia-financeira-da-agenda.md) ·
[ADR 0009](0009-contrato-rde-local-e-limites-de-interoperabilidade.md) ·
[Seleção nominal](../elegibilidade-duplicatas.md#seleção-nominal-de-múltiplos-iuds)

## Decisão complementar do incremento 3 — IOF e tarifas

### Regra fiscal e recorte histórico

O desconto bancário de duplicatas é tratado como IOF-Crédito. O contribuinte
é o Sacador que toma o crédito. Na operação real, a instituição financeira
cobra e recolhe o tributo na forma do Decreto 6.306/2007. A base de cálculo
corresponde ao valor do direito creditório deduzido dos juros antecipados.
O cálculo usa o prazo de cada IUD e limita a parcela diária a 365 dias.
[Decreto 6.306/2007, arts. 3º–7º e 10][iof] · [IN RFB 1.969/2020, arts. 2º e 5º–6º][in-iof]

O Decreto 12.466/2025 elevou a diária do crédito para PJ a partir de
23/05/2025. O Decreto 12.467/2025 ajustou regras cambiais. O Decreto
12.499/2025 manteve as novas diárias e restabeleceu o adicional de 0,38%
para o desconto. O Decreto Legislativo 176/2025 sustou esses atos em
27/06/2025. A decisão cautelar conjunta de 16/07/2025 nas ADIs 7827 e 7839 e
na ADC 96 restabeleceu a eficácia do Decreto 12.499, com ressalva para
risco sacado. O esclarecimento de 18/07 afastou a aplicação da majoração
durante a suspensão.
[Decreto 12.466/2025][iof-maio] · [Decreto 12.467/2025][iof-cambio] ·
[Decreto 12.499/2025][iof-junho] · [Decreto Legislativo 176/2025][iof-sustacao] ·
[STF, ADI 7827][stf-iof] · [Receita Federal, orientação de julho de 2025][rfb-iof]

A primeira data de antecipação suportada é **17/07/2025**, o primeiro dia
civil completo após a decisão de 16/07. Esse corte é uma escolha do Banco DUP.
Datas anteriores retornam `VIGENCIA_FISCAL_FORA_DO_RECORTE`. A regra aplicada
tem o identificador `DESCONTO_PJ_DECRETO_12499_2025`. A data fiscal é a data
de antecipação da simulação, que no fluxo RDE corresponde à data comercial
da referência da fotografia. As fontes normativas e judiciais foram revisadas
em **17/12/2026**. Os resultados para datas futuras projetam a regra revisada.
A vigência na data da operação exige confirmação normativa.

### Base, enquadramento e arredondamento

- **Base por IUD.** Consumir o valor antecipado antes de tributos e tarifas
  produzido pelo motor de desconto. No cenário de liquidação parcial, o saldo
  comprovado representa o principal integral do direito remanescente
  hipoteticamente negociado. A base da operação é a soma dessas antecipações.
- **Alíquotas.** A regra geral para PJ usa 0,0082% ao dia e adicional de 0,38%.
  Para optante pelo Simples Nacional, inclusive MEI, a diária é 0,00274%
  quando o valor da operação for igual ou inferior a R$ 30.000,00 e o
  enquadramento estiver comprovado. O art. 45, II, prevê documentação na
  operação real. O simulador recebe o enquadramento como premissa explícita.
  O Banco DUP afere o limite uma vez sobre a base total do lote do mesmo
  Sacador e desembolso. Acima do limite, a diária geral vale para todo o lote
  quando a operação pertence ao universo suportado de PJ no regime geral ou
  no Simples Nacional. Se a única dúvida for a opção pelo Simples, o cálculo
  acima do limite segue pela diária geral e, dentro do limite, retorna
  `OPCAO_PELO_SIMPLES_DESCONHECIDA`. Enquadramento completamente desconhecido
  ou sabidamente fora desse recorte torna o IOF indeterminado em qualquer
  valor, com motivo explícito e sem líquido estimado. [Decreto 6.306/2007,
  art. 7º, II, VI e § 15, e art. 45, II][iof] · [LC 123/2006, art. 13, § 1º, I][simples]
- **IOF por operação.** Somar `baseIud × alíquotaDiária × min(diasCorridos, 365)`
  em precisão decimal. Calcular o adicional sobre a base total. Arredondar
  cada componente consolidado uma vez em centavos com `HALF_UP` e somar os
  dois valores. Esse arredondamento é uma convenção do Banco DUP para a
  simulação. As contribuições diárias preservam o vencimento de cada IUD.
  A saída apresenta os componentes por operação, com rateio por IUD fora
  deste incremento.

### Tarifa e resultado

A tarifa é uma premissa explícita da operação, em BRL com centavos exatos,
deduzida na liberação. Tarifa desconhecida permite informar o valor após
IOF e antes de tarifa, quando houver IOF calculável. Tarifa zero declarada
permite estimar o líquido nas mesmas condições. O líquido estimado exige
IOF calculado, tarifa informada e resultado positivo. Impedimentos saem com
motivo explícito. O encargo do desconto, o IOF e a tarifa afetam a liberação
ao Sacador. O saldo remanescente a vencer do Sacado permanece o montante do
direito creditório no cenário. [Resolução CMN 3.919/2010, arts. 1º e 15][tarifas-bcb]

A simulação com custos compõe o resultado do motor existente em Java, sem
reler a fotografia. Com antecipação de R$ 9.700,00, 45 dias e PJ no regime
geral, o IOF diário é R$ 35,79, o adicional é R$ 36,86 e uma tarifa de R$ 10,00
resulta em líquido estimado de R$ 9.617,35. Cobrança, recolhimento, IOF
complementar e regimes especiais pertencem a outros casos de uso. O CET
regulatório depende dos fluxos e das premissas aplicáveis à oferta, incluindo
o prazo de 30 dias e o limite pactuado para desconto conforme o art. 6º.
[Resolução CMN 4.881/2020, arts. 1º e 3º–7º][cmn-4881-cet]

## Validação vertical do incremento 4

`FluxoJornadaRdeVerticalTests` executa `simularComCustos` no Banco DUP pelo
HTTP real da Signatária, com API, Worker e PostgreSQL descartável. O cenário
confere os IUDs selecionados, o encargo e a antecipação por duplicata e os
valores consolidados de IOF, tarifa e líquido estimado. A simulação resolve
lista, detalhe e resumo uma vez e consulta cada IUD solicitado uma vez. Um
Opt-out efetivado entre os GETs por IUD encerra a chamada no `404`, sem devolver
simulação ou custos parciais. Os testes unitários dos motores preservam a
cobertura das regras e dos limites fiscais.
[Evidências da entrega](../roadmap.md#simulação-de-desconto-de-duplicatas-escriturais)

O Merge Commit preservou os quatro incrementos. O check **Build e testes**
passou na revisão do PR. A CI pós-merge foi aprovada e a publicação no GHCR
foi concluída para o merge.
[PR #48](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/48) ·
[Merge `1764c8515a6e64dc6594bddf1e6774815a39747b`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/1764c8515a6e64dc6594bddf1e6774815a39747b) ·
[Check do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50127413458/job/154565317030)

[bcb-339]: https://www.bcb.gov.br/estabilidadefinanceira/exibenormativo?numero=339&tipo=Resolu%C3%A7%C3%A3o+BCB
[lei-5474]: https://www.planalto.gov.br/ccivil_03/leis/l5474.htm
[bcb-3050]: https://aprendervalor.bcb.gov.br/content/estabilidadefinanceira/Leiaute_de_documentos/scrdoc3050/Instrucoes_de_preenchimento_Documento_3050.pdf#page=14
[daniele]: https://www.danielebanco.com.br/blog/desconto-de-duplicatas/
[cbc]: https://anaiscbc.abcustos.org.br/anais/article/download/1141/1141#page=4
[itau]: https://banklineplus.itau.com.br/V1/EMP/PDF/CondicoesGeraisDescontoeAntecipacao_26082015.pdf#page=3
[cmn-4881]: https://www.bcb.gov.br/content/estabilidadefinanceira/especialnor/Resolu%C3%A7%C3%A3o4881.pdf#page=1
[iof]: https://www.planalto.gov.br/ccivil_03/_ato2007-2010/2007/decreto/d6306compilado.htm
[in-iof]: https://normas.receita.fazenda.gov.br/sijut2consulta/link.action?idAto=111336
[iof-maio]: https://www.planalto.gov.br/ccivil_03/_ato2023-2026/2025/decreto/d12466impressao.htm
[iof-cambio]: https://www.planalto.gov.br/ccivil_03/_ato2023-2026/2025/decreto/d12467impressao.htm
[iof-junho]: https://www.planalto.gov.br/ccivil_03/_ato2023-2026/2025/decreto/d12499.htm
[iof-sustacao]: https://www.planalto.gov.br/ccivil_03/dlg/dlg176-2025-cn.htm
[stf-iof]: https://portal.stf.jus.br/processos/detalhe.asp?incidente=7280244
[rfb-iof]: https://www.gov.br/fazenda/pt-br/canais_atendimento/imprensa/notas-a-imprensa/2025/julho/receita-federal-do-brasil-explica-como-ficam-os-pagamentos-do-iof-diante-do-novo-entendimento/
[simples]: https://www.planalto.gov.br/ccivil_03/leis/lcp/lcp123.htm
[tarifas-bcb]: https://www.bcb.gov.br/estabilidadefinanceira/exibenormativo?numero=3919&tipo=RESOLU%C3%87%C3%83O
[cmn-4881-cet]: https://www.bcb.gov.br/content/estabilidadefinanceira/especialnor/Resolu%C3%A7%C3%A3o4881.pdf#page=2
