# ADR 0012 — Simulação de desconto de duplicatas escriturais

**Status:** Aceito em Architecture Review. O incremento 1 entrega o motor de domínio. O incremento 2 compõe a simulação com a seleção nominal e as evidências da fotografia RDE.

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
  antes de tributos e tarifas. Taxa efetiva, CET, tarifas e IOF ficam fora do
  cálculo entregue. [Resolução CMN 4.881/2020, arts. 1º e 3º–4º][cmn-4881] ·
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

[bcb-339]: https://www.bcb.gov.br/estabilidadefinanceira/exibenormativo?numero=339&tipo=Resolu%C3%A7%C3%A3o+BCB
[lei-5474]: https://www.planalto.gov.br/ccivil_03/leis/l5474.htm
[bcb-3050]: https://aprendervalor.bcb.gov.br/content/estabilidadefinanceira/Leiaute_de_documentos/scrdoc3050/Instrucoes_de_preenchimento_Documento_3050.pdf#page=14
[daniele]: https://www.danielebanco.com.br/blog/desconto-de-duplicatas/
[cbc]: https://anaiscbc.abcustos.org.br/anais/article/download/1141/1141#page=4
[itau]: https://banklineplus.itau.com.br/V1/EMP/PDF/CondicoesGeraisDescontoeAntecipacao_26082015.pdf#page=3
[cmn-4881]: https://www.bcb.gov.br/content/estabilidadefinanceira/especialnor/Resolu%C3%A7%C3%A3o4881.pdf#page=1
[iof]: https://www.planalto.gov.br/ccivil_03/_ato2007-2010/2007/decreto/d6306compilado.htm
