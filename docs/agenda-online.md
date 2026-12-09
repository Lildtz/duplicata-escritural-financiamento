# Agenda Online — Entrega 5.4.5.2

A fundação interna da Agenda Online está no módulo `registro.agenda` da
Signatária simulada. A aplicação recebe um comando local e mantém seu
processamento. Worker, agendador, materialização e transporte HTTP estão
previstos nos incrementos seguintes.

## Referências da especificação

| Evidência pública reaproveitada da 5.4.5.1 | Uso nesta etapa |
| --- | --- |
| Manual de Operações B3, v5.1 de 03/08/2026, §§ 8.2.1–8.2.5, pp. 59–67 | Solicitação, processamento, listagem, detalhe, Carteira e duplicatas da Carteira. As referências externas e o IUD orientam o desenho interno. [Manual de Operações](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=58) |
| Manual de Normas B3, edição de 30/06/2026 indicada no arquivo, e Convenção de Duplicatas Escriturais | Referências normativas para o acesso pelo Financiador, a Agenda e a identidade escritural. [Manual de Normas](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf) · [Convenção](https://www.bcb.gov.br/content/estabilidadefinanceira/spb_docs/convencoes/Conven%C3%A7%C3%A3o%20entre%20Entidades%20Registradoras%2C%20Deposit%C3%A1rios%20Centrais%20e%20Escrituradores%20-%20Duplicatas%20Escriturais.pdf) |
| Catálogo de APIs, pacote Duplicata Escritural | Referência para o futuro transporte. Os schemas oficiais restritos ficaram sem verificação. [Catálogo](https://developers.b3.com.br/apis?tag=DUPLICATA+ESCRITURAL) · [API de Agenda](https://developers.b3.com.br/api-details?Itemid=171&apiId=a640060b-0ce3-4e92-8821-c589da824e41&managerId=1&swaggerVersion=3.0&type=rest&usage=api) |

A hipótese local é uma Agenda ativa, pontual e materializada para um
Financiador específico de um Sacador PJ, isolado pelo CNPJ completo. O
comando exige aceite positivo dos termos pelo Financiador. Recorrência,
intermediação e seleção de Sacados ficam fora do subconjunto. Os filtros
opcionais de vencimento e valor de face têm limites inclusivos e unilaterais
ou bilaterais. Os valores são normalizados em centavos no domínio e serão
aplicados ao valor de face na materialização.

O valor `B3` documentado para `registradoraOrigem` será usado no futuro
transporte para o participante simulado. A autoridade da evidência local
continua sendo `SIGNATARIA_SIMULADA`. A evidência é produzida pelo simulador.
Não há integração real ou homologação com B3 ou Núclea.

## Fronteiras e identidades

- **Escrituração** fornece os fatos das duplicatas em um único comando SQL,
  filtrado por UUID e CNPJ completo do Sacador e por `escriturada_em <= referência`.
  A projeção inclui UUID, IUD, CNPJ do Sacado, vencimento, faturamento,
  valor de face e instante de Escrituração. A referência limita as linhas
  visíveis no snapshot da instrução. Ela não reconstrói retroativamente
  transações concluídas depois da consulta.
- **Opt-in** é proprietário da autorização. A Agenda conserva a FK do
  Opt-in original e as identidades completas das partes. Uma concessão
  posterior não autoriza uma Agenda ligada a uma concessão anterior.
- **Disponibilidade** mantém as evidências e suas regras. A Agenda é
  responsável pela solicitação e pela futura fotografia dos membros.
  A análise de crédito continua com o Banco DUP.

A V9 cria `escrituradora.processamento_agenda` e `escrituradora.item_agenda`.
O processamento começa em `PENDENTE` e tem espaço para reserva, tentativa,
recuperação, diagnóstico e resultado. O PostgreSQL gera na inserção as
referências distintas por tipo de recurso para processamento, Agenda e
Carteira, reutilizando a técnica do Opt-in com UUID aleatório e Base64 URL
em 20 caracteres. Cada coluna é única e sensível à caixa. O UUID interno
é a chave primária. As referências são reservadas no recebimento. No
futuro contrato local, `idAgenda` identifica a Agenda administrativamente
e pode aparecer na listagem em `EM_PROCESSAMENTO` para uma solicitação
autorizada. O conteúdo financeiro exige materialização concluída e
autorização vigente. O detalhe da Agenda disponível usará `idCarteira`.
A consulta de processamento não incluirá `idAgenda` quando o contrato de
referência não documentar o campo. A referência da Carteira é uma hipótese
local. Um estabelecimento tem uma Carteira lógica por Agenda.
A chave de uma Unidade de Duplicatas é CNPJ do Sacador, CNPJ do Sacado e
vencimento. O IUD vem exclusivamente da Escrituração.

O JDBC insere o comando e reconstitui o estado por referência, UUID e CNPJ
do Financiador. Essa leitura acompanha o processamento do próprio
Financiador. Ela não libera itens da Agenda. As constraints da V9 protegem
referências, parâmetros, reservas, resultados e a unicidade por UUID e
IUD na fotografia. A gravação atômica dos itens com o resultado pertence
ao futuro executor. Os estados internos são `PENDENTE`, `EM_EXECUCAO`,
`CONCLUIDO`, `REJEITADO` e `FALHA_DEFINITIVA`. O eventual mapeamento para
`PROCESSANDO`, `CONCLUIDO` e `ERRO` é responsabilidade do transporte.

## Autorização e concorrência

A operação de Opt-in exige uma transação existente com escrita permitida.
O JDBC participa da mesma conexão. O primeiro acesso busca a referência
pública sob o UUID e o CNPJ completo do Financiador, adquire `FOR SHARE` e
confere o CNPJ completo do Sacador. A operação pelo Opt-in original
preserva também o UUID do Sacador. Cada decisão protegida consulta o
cadastro atual pela Escrituração, na mesma transação, e exige que o
Sacador exista, corresponda ao UUID e ao CNPJ completo do Opt-in e esteja
habilitado. Depois da aquisição do lock, `OptIn.autoriza()` decide com o
relógio da aplicação truncado a microssegundos. A vigência inclui o início
e exclui o fim.

O chamador mantém a mesma transação durante a operação protegida. Na
admissão, a aplicação captura o recebimento antes de buscar o lock,
insere o comando sob o lock e revalida antes de retornar. Se a vigência
expirar antes dessa decisão final, a transação desfaz a inserção. Para a
futura materialização, o ponto final de decisão fica após preparar os
dados e imediatamente antes de concluir, ainda sob o lock. Uma operação
admitida na vigência pode confirmar fisicamente depois dela. O instante
de decisão não é o instante físico do commit. Cada leitura futura de dados
financeiros deverá revalidar a concessão original, inclusive a cada página.

A ordem é linha do processamento, quando existente, linha do Opt-in e
então as leituras ou escritas do resultado. Uma futura consulta que use
múltiplos Opt-ins deve adquiri-los em ordem determinística de UUID. A
transação tem timeout limitado e os caminhos sob lock só usam fontes
locais. As operações seguem o isolamento `READ COMMITTED` existente.
A serialização proporcionada pelos locks de linha cobre Opt-in e Opt-out.
A leitura do cadastro observa os dados visíveis na instrução e não
serializa alterações cadastrais concorrentes.

No Opt-out, os dois comandos adquirem `FOR UPDATE` antes de capturar o
instante de efetivação. Após a espera, o worker verifica a reserva e o
agregado recarregado. A evidência de impedimento exigida pelo Opt-out do
Sacador usa o mesmo instante da efetivação e da auditoria. Cancelamento,
auditoria e conclusão confirmam juntos. A versão otimista continua
protegendo as alterações. Um Opt-out confirmado primeiro é observado
pela Agenda. Se a Agenda adquire o lock primeiro, o Opt-out aguarda.
O cancelamento posterior bloqueia novos acessos e não revoga dados já
entregues.

## Materialização e próximos incrementos

Pertença à Agenda ativa, disponibilidade registral, saldo remanescente e
elegibilidade financeira são decisões independentes. Uma duplicata ativa
em aberto pertence. Uma ativa parcialmente liquidada, comprometida ou
bloqueada pode pertencer. Canceladas ou integralmente liquidadas ficam
fora. Evidência ausente, insuficiente ou contraditória sobre pertença
causa falha explícita. A futura classificação verifica identidade,
origem, validade e coerência da evidência. A classificação deverá garantir
a situação `ATIVA`, implícita na pertença à Agenda. A fotografia preservará
integralmente os fatos capturados, incluindo pagamento, comprometimento e
bloqueios pelo Sacador e por constrição judicial, além da identidade,
origem, versão, origem de Escrituração, referência temporal e validade.
Estados desconhecidos são preservados sem preenchimento favorável padrão.
A fotografia não infere dados de emissão, liquidação ou saldo.

- **5.4.5.3** implementará reserva, execução, classificação de pertença,
  fotografia e conclusão atômica, usando as identidades já persistidas.
- **5.4.5.4** implementará o transporte, estados públicos, segurança e
  paginação. A referência de Agenda não constitui prova de autorização.
- **5.4.6** tratará Carteiras, Unidades, disponibilidade e representação
  financeira. O valor de face da projeção não representa saldo remanescente.

[Opt-in e processamento durável](opt-in-rde.md) · [Escrituração e IUD local](escrituracao-manual.md#identificador-único-da-duplicata--entrega-5442)
