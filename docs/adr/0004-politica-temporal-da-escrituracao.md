# ADR 0004 — Política temporal da Escrituração

**Status:** Aceito — implementação integrada à `main` pelo [PR #17](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/17)

**Data:** 2026-12-09

**Escopo:** Recebimento e processamento durável da Escrituração da Signatária simulada

## 1. Contexto

Antes da correção, o recebimento normal gravava `recebido_em` com
`CURRENT_TIMESTAMP` do PostgreSQL e herdava o default da V2 para
`proxima_execucao_em`. O worker usava o `Clock` da JVM para selecionar e
validar a reserva. A seleção SQL operava com precisão de microssegundos
e o domínio comparava o `Instant` original.

Em reprodução controlada com PostgreSQL real e o worker da aplicação, um
atraso de 9 ms no relógio de decisão em relação ao agendamento deixou o
comando `PENDENTE`, com zero tentativas, pelos caminhos normal e legado.
Os comandos concluíram na igualdade. A 1 ns antes do agendamento, o SQL
selecionou a linha após normalizar o parâmetro à precisão persistida e
o Java recusou a reserva. Expiração e recuperação também foram exercitadas
no limite, com reexecução obsoleta sem efeito.

Os dois mecanismos foram demonstrados. A atribuição causal dos episódios
históricos da regressão V8 → V9 e da fixture de JSON legado permanece
indeterminada, pois faltam os instantes efetivos das tentativas que falharam.

## 2. Problema

Uma decisão operacional deve produzir o mesmo resultado no seletor SQL e
no agregado Java. A admissão e o agendamento inicial precisam usar uma
referência coerente com a elegibilidade no worker.

## 3. Alternativas consideradas

- **A — Ajustar somente as fixtures.** Torna os testes reproduzíveis, mas
  deixa os dois mecanismos presentes no caminho de produção.
- **B — Unificar fonte e precisão na aplicação atual.** Segue o precedente
  de Opt-in e Agenda e permite corrigir a Escrituração sem evoluir o schema.
- **C — Usar uma autoridade temporal de coordenação comum entre processos.**
  Pode atender hosts independentes. Exige avaliar o momento de leitura, o
  custo e as garantias durante espera por locks e coexistência de versões.

## 4. Decisão

Adotar **B** para a correção imediata. Usar o `Clock` injetado e truncar
os instantes das decisões operacionais a microssegundos. Persistir explicitamente
`recebido_em` e `proxima_execucao_em` a partir do mesmo instante de
admissão. Para cada decisão, usar o mesmo instante normalizado nos
parâmetros SQL e nas verificações Java. Prazos derivados devem ser
representáveis na precisão persistida. A política de intervalos
configuráveis deve tratar essa precisão explicitamente.

Preservar máquina de estados, idempotência, reservas, retentativas,
recuperação e data comercial das validações. As colunas existentes
atendem à decisão. A correção imediata dispensa migration e preserva a V2
e os registros históricos. A admissão deriva a data comercial em UTC do
mesmo instante persistido. A duração da reserva e as esperas de retentativa
devem ser múltiplos inteiros de microssegundo. Valores fora dessa precisão
impedem a inicialização com a configuração inválida.

## 5. Consequências e revisão futura

A normalização remove a divergência entre as comparações da decisão e
facilita testes nos limites. A fonte comum no processo atual não garante
sincronismo entre relógios de JVMs distintas. Antes de operar publishers
e consumers distribuídos, avaliar formalmente a autoridade temporal
das decisões de coordenação. O PostgreSQL é um candidato. A avaliação
deve considerar a diferença entre início de transação e instante de
decisão após locks. Uma alteração temporal nos demais módulos requer
revisão própria.

O [ADR 0010](0010-autoridade-temporal-distribuida-da-signataria.md)
complementa esta política para múltiplas JVMs e preserva as regras de
precisão e os prazos persistidos.

[Fluxo atual da Escrituração](../processamento-assincrono-escrituracao.md) ·
[Aceite e evidências da correção](../roadmap.md#correção-temporal-da-escrituração) ·
[ADR 0003](0003-consolidacao-papeis-signataria.md) ·
[ADR 0007](0007-topologia-operacional-api-worker.md)

Registro original do commit local `eb4153dcd5b9b7a3c0f0ff298819f3c8197d4474`, na branch `feat/consultas-carteira-rde`.
