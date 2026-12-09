# ADR 0008 — Imutabilidade da fotografia financeira da Agenda

**Status:** Aceito para a Entrega 5.4.6.3. A fotografia financeira da Agenda está implementada na Signatária simulada.

**Data:** 2026-12-09

## Contexto

A Agenda materializa membros sob o Opt-in original. A 5.4.6.2 projeta da
fotografia valores nominais por Carteira e Unidade representada. A quantificação
do saldo e dos efeitos registrais requer evidências próprias e pode permanecer
indeterminada mesmo quando a pertença está comprovada. Consultar o catálogo
atual em uma leitura histórica alteraria o significado dessa fotografia.

## Decisão

1. Escrituração continua responsável pela emissão, pelo IUD e pelo valor
   nominal. O catálogo simulado declara fatos financeiros, proveniência,
   vigência, efeitos e coberturas. O worker da Agenda valida o recorte e
   persiste o resultado tipado por item em JSONB na V10. A transação já
   existente publica a versão financeira junto com a conclusão, protegida
   pela reserva vigente e pelo Opt-in original.
2. A consulta interna revalida a concessão original e usa os fatos
   persistidos. Uma nova solicitação pode capturar fatos diferentes. O
   nominal permanece independente e a evidência ausente ou contraditória
   não muda a pertença comprovada. Se a divergência comprometer a decisão
   de pertença, rejeitar a fotografia. Preservar as fotografias legadas
   sem preenchimento retroativo. Erros de persistência ou versões
   incompatíveis interrompem a leitura financeira. A leitura verifica as
   invariantes das medidas com os fatos categóricos, efeitos e alocações
   da própria fotografia. Ela preserva estados desconhecidos ou
   contraditórios legítimos.
3. Saldo usa a base `PRINCIPAL_REMANESCENTE` e pagamento acumulado usa
   `PRINCIPAL_PAGO`, ambos explicitamente atestados em BRL com centavos
   exatos. O saldo é independente do valor de face e do principal pago.
   Comprometimento e conjunto dos efeitos quantificam principal remanescente
   com consolidação e cobertura próprias. Quando ambos estão comprovados,
   o conjunto inclui ao menos o comprometimento e acrescenta no máximo
   a soma das parcelas comprovadas dos demais efeitos. Sem outros
   efeitos, os valores coincidem. Uma incompatibilidade mútua torna os
   dois consolidados contraditórios, sem inferir sobreposição.
   Validar identidade, vigência e alocação. Um efeito de Unidade pode anteceder a emissão. Sua
   alocação só é aplicável à Duplicata desde a emissão e a existência do efeito.
4. Agregar deterministicamente em Java por medida e por contribuição de
   Duplicata. Preservar `COMPROVADO`, `DESCONHECIDO` e `CONTRADITÓRIO`.
   Divulgar internamente um total somente com cobertura integral da
   medida, inclusive zero quando comprovado. Limitar a projeção às
   Unidades representadas pelos membros materializados.

## Alternativas e trade-offs

| Alternativa | Consequência |
| --- | --- |
| Consultar a fonte no momento da leitura | Evita persistência adicional. Perde reprodutibilidade quando o catálogo muda e mistura referências temporais. |
| Normalizar efeitos e alocações em tabelas próprias | Facilita filtros e constraints SQL por fato. Acrescenta tabelas, joins e ciclo de evolução sem consulta individual de efeitos fora da fotografia. |
| Documento tipado por item e versão no processamento | Mantém fatos e proveniência junto ao item, com uma migration aditiva e a transação existente. PostgreSQL valida a forma básica e Java valida o documento e a suficiência. A leitura financeira percorre os itens materializados. |

## Limites e revisão

Os fatos são simulados e históricos dentro da referência da Agenda. A Agenda
não decide disponibilidade atual, elegibilidade ou contratação de crédito.
A leitura percorre todos os itens do recorte e mantém o lock compartilhado
da concessão até a revalidação. Isso preserva a autorização durante a
agregação e exige reavaliação de escala para fotografias maiores.
A equivalência das bases e totais internos com campos públicos da B3
continua sem comprovação. A 5.4.6.4 expõe as medidas sob nomes locais, conforme o [ADR 0009](0009-contrato-rde-local-e-limites-de-interoperabilidade.md).
Rever esta decisão se houver consulta de
efeitos fora da fotografia, outra fonte de evidência, necessidade de
indexação ou escala incompatível com a leitura dos itens.

[Guia da Agenda](../agenda-online.md#fotografia-financeira) ·
[ERD da Agenda](../modelo-de-dominio-e-dados.md#erd-da-agenda-online) ·
[Fronteiras institucionais](0005-independencia-institucional-e-mensageria-interna.md) ·
[Roadmap](../roadmap.md#evidências-financeiras-e-fotografia-da-agenda--5463)
