# Agenda Online

A fundação interna da Agenda Online está no módulo `registro.agenda` da
Signatária simulada. A aplicação recebe um comando local e mantém seu
processamento. O worker materializa a fotografia, com agendamento local
opcional. O transporte HTTP local disponibiliza solicitação, acompanhamento,
listagem e detalhe da Agenda ativa.

## Referências da especificação

| Evidência pública reaproveitada da 5.4.5.1 | Uso nesta etapa |
| --- | --- |
| Manual de Operações B3, v5.1 de 03/08/2026, §§ 8.2.1–8.2.5, pp. 59–67 | Solicitação, processamento, listagem, detalhe, Carteira e duplicatas da Carteira. As referências externas e o IUD orientam o desenho interno. [Manual de Operações](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=58) |
| Manual de Normas B3, edição de 30/06/2026 indicada no arquivo, e Convenção de Duplicatas Escriturais | Referências normativas para o acesso pelo Financiador, a Agenda e a identidade escritural. [Manual de Normas](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf) · [Convenção](https://www.bcb.gov.br/content/estabilidadefinanceira/spb_docs/convencoes/Conven%C3%A7%C3%A3o%20entre%20Entidades%20Registradoras%2C%20Deposit%C3%A1rios%20Centrais%20e%20Escrituradores%20-%20Duplicatas%20Escriturais.pdf) |
| Catálogo de APIs, pacote Duplicata Escritural | Referência de transporte. Os schemas oficiais restritos ficaram sem verificação. [Catálogo](https://developers.b3.com.br/apis?tag=DUPLICATA+ESCRITURAL) · [API de Agenda](https://developers.b3.com.br/api-details?Itemid=171&apiId=a640060b-0ce3-4e92-8821-c589da824e41&managerId=1&swaggerVersion=3.0&type=rest&usage=api) |

A hipótese local é uma Agenda ativa, pontual e materializada para um
Financiador específico de um Sacador PJ, isolado pelo CNPJ completo. O
comando exige aceite positivo dos termos pelo Financiador. Recorrência,
intermediação e seleção de Sacados ficam fora do subconjunto. Os filtros
opcionais de vencimento e valor de face têm limites inclusivos e unilaterais
ou bilaterais. Os valores são expressos em reais, com precisão de centavos,
e aplicados ao valor de face na materialização.

O transporte usa o valor documentado `B3` para `registradoraOrigem` no
cenário simulado. A autoridade da evidência local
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
  responsável pela solicitação e pela fotografia dos membros.
  A análise de crédito continua com o Banco DUP.

`ConsultaEscrituracaoAgenda` usa `JdbcClient` para extrair somente os
campos necessários do JSONB, com conversão explícita de datas e valor
nominal e ordenação por instante de Escrituração e UUID. A leitura usa
os caminhos já presentes no JSONB histórico e evita transferir e
desserializar o documento inteiro. A leitura pela entidade JPA ou por
uma projeção JPQL do atributo `dados` carrega todo o documento e aplica
as validações do tipo `DadosEscrituracao`. Uma projeção SQL nativa via
Spring Data JPA poderia repetir o mesmo `SELECT`, com outro mapeamento
do resultado e ganho técnico ainda por demonstrar.

A consulta participa da transação `READ COMMITTED` da materialização,
sob o lock do Opt-in original. A abrangência, a pertença e a avaliação
financeira são decididas em Java com a mesma referência. A autorização
é revalidada antes da conclusão, e as consultas posteriores usam a
fotografia persistida.

A V9 cria `escrituradora.processamento_agenda` e `escrituradora.item_agenda`.
O processamento começa em `PENDENTE` e tem espaço para reserva, tentativa,
recuperação, diagnóstico e resultado. O PostgreSQL gera na inserção as
referências distintas por tipo de recurso para processamento, Agenda e
Carteira, reutilizando a técnica do Opt-in com UUID aleatório e Base64 URL
em 20 caracteres. Cada coluna é única e sensível à caixa. O UUID interno
é a chave primária. As referências são reservadas no recebimento. No
contrato local, `idAgenda` identifica a Agenda administrativamente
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
IUD na fotografia. O executor grava os itens e o resultado na mesma
transação. Os estados internos são `PENDENTE`, `EM_EXECUCAO`,
`CONCLUIDO`, `REJEITADO` e `FALHA_DEFINITIVA`. O eventual mapeamento para
`PROCESSANDO`, `CONCLUIDO` e `ERRO` é responsabilidade do transporte.

## Autorização e concorrência

A operação de Opt-in exige uma transação existente com escrita permitida.
O primeiro acesso usa `PESSIMISTIC_READ` na mesma transação. A consulta
busca a referência pública sob o UUID e o CNPJ completo do Financiador,
adquire `FOR SHARE` no PostgreSQL e
confere o CNPJ completo do Sacador. A operação pelo Opt-in original
preserva também o UUID do Sacador. Cada decisão protegida consulta o
cadastro atual pela Escrituração, na mesma transação, e exige que o
Sacador exista, corresponda ao UUID e ao CNPJ completo do Opt-in e esteja
habilitado. Depois da aquisição do lock, `OptIn.autoriza()` decide com
uma amostra de `clock_timestamp()` do PostgreSQL em microssegundos. A
vigência inclui o início e exclui o fim.

O chamador mantém a mesma transação durante a operação protegida. Na
admissão, a aplicação captura o recebimento antes de buscar o lock,
insere o comando sob o lock e revalida antes de retornar. Se a vigência
expirar antes dessa decisão final, a transação desfaz a inserção. Para a
materialização, o ponto final de decisão fica após inserir os itens e
antes de concluir, ainda sob o lock. Uma operação
admitida na vigência pode confirmar fisicamente depois dela. O instante
de decisão não é o instante físico do commit. Cada leitura de dados
protegidos revalida a concessão original, inclusive a cada página. Os
horários dos metadados HTTP servem à resposta. A vigência e a referência
dos recebíveis são determinadas na transação autorizada.
[ADR 0010](adr/0010-autoridade-temporal-distribuida-da-signataria.md)

A ordem é linha do processamento, quando existente, linha do Opt-in e
então as leituras ou escritas do resultado. Consultas que usam múltiplos
Opt-ins os adquirem em ordem determinística de UUID. A
transação tem timeout limitado e os caminhos sob lock só usam fontes
locais. As operações seguem o isolamento `READ COMMITTED` existente.
A serialização proporcionada pelos locks de linha cobre Opt-in e Opt-out.
A leitura do cadastro observa os dados visíveis na instrução e não
serializa alterações cadastrais concorrentes.

No Opt-out, os dois comandos adquirem `FOR UPDATE` via JDBC antes de capturar o
instante de efetivação. Após a espera, o worker verifica a reserva e o
agregado recarregado. A evidência de impedimento exigida pelo Opt-out do
Sacador usa o mesmo instante da efetivação e da auditoria. Cancelamento,
auditoria e conclusão confirmam juntos. A versão otimista continua
protegendo as alterações. Um Opt-out confirmado primeiro é observado
pela Agenda. Se a Agenda adquire o lock primeiro, o Opt-out aguarda.
O cancelamento posterior bloqueia novos acessos e não revoga dados já
entregues.

O Hibernate com o dialeto PostgreSQL gera `FOR NO KEY UPDATE` para
`PESSIMISTIC_WRITE`. Esse lock bloqueia `FOR SHARE`, mas aceita
`FOR KEY SHARE`. O Opt-out conserva `FOR UPDATE` para manter a exclusão
também contra `FOR KEY SHARE`.

### Sequência de leitura concorrente com Opt-out

Nível comportamento · **As-Is** · Consulta do detalhe da Agenda ou das
duas rotas de Carteira no perfil `local`, com a leitura adquirindo primeiro
o lock no PostgreSQL da Signatária. O Opt-out já foi
recebido pelo contrato HTTP assíncrono. O worker só efetiva a revogação
após obter o lock exclusivo.

```mermaid
---
config:
  sequence:
    wrap: true
    width: 100
    actorMargin: 27
    mirrorActors: false
---
sequenceDiagram
    accTitle: Consulta da Agenda concorrente com o worker de Opt-out
    actor F as Financiador
    participant A as API<br/>Signatária
    participant P as PostgreSQL<br/>Signatária
    participant W as Worker<br/>de Opt-out
    F->>A: GET detalhe, Carteira ou duplicatas da Carteira
    A->>P: FOR SHARE no Opt-in original<br/>PESSIMISTIC_READ na mesma transação
    P-->>A: Concessão sob lock compartilhado
    A->>P: Valida cadastro e lê fotografia autorizada
    opt Carteira ou duplicatas da Carteira
        A->>A: Compõe nominal e financeiro da fotografia
    end
    W->>P: T1 reserva o processamento durável
    W->>P: T2 bloqueia o processamento<br/>e pede FOR UPDATE no Opt-in via JDBC
    Note over P,W: Opt-out aguarda o FOR SHARE
    A->>A: Revalida a autorização com o lock retido
    A->>P: Commit da leitura e liberação do lock
    P-->>W: Concessão sob lock exclusivo
    W->>W: Revalida reserva e calcula efetivação
    W->>P: Commit de revogação, auditoria e conclusão
    A-->>F: HTTP 200 da leitura admitida anteriormente
    Note over F,A: Entrega HTTP antes ou depois da revogação
    F->>A: Novo GET protegido
    A->>P: Revalida o Opt-in original
    P-->>A: Concessão revogada
    A-->>F: HTTP 404
```

Se o Opt-out confirmar primeiro, a primeira leitura já observa a
revogação. A listagem exclui a Agenda e o polling administrativo próprio
segue disponível. Uma nova concessão não muda o vínculo com o Opt-in
original. [ADR 0005](adr/0005-independencia-institucional-e-mensageria-interna.md) ·
[ADR 0007](adr/0007-topologia-operacional-api-worker.md) ·
[ADR 0009](adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md)

## Processamento assíncrono

No Worker com perfil `local`, habilite `signataria.agenda.processamento.habilitado=true`
para o agendador. O padrão é desabilitado. O prefixo também aceita
`polling` (1 s), `maximo-tentativas` (3), `espera-segunda-tentativa` (5 s),
`espera-terceira-tentativa` (30 s), `duracao-reserva` (60 s) e
`timeout-execucao` (10 s). Essa política é local ao simulador. Uma falha
em um ciclo de polling é registrada e deixa o banco disponível para o
ciclo seguinte.

- **Reserva e recuperação.** A primeira transação seleciona com
  `FOR UPDATE SKIP LOCKED`, prioriza reservas expiradas e ordena cada
  seleção por vencimento da reserva ou próxima execução, seguido do UUID
  interno. A reserva muda `PENDENTE` para `EM_EXECUCAO`, incrementa a
  tentativa e grava um novo token. Uma reserva expirada volta a
  `PENDENTE` com backoff ou termina em `FALHA_DEFINITIVA` quando esgota
  as tentativas. A recuperação usa as linhas duráveis após reinício.
- **Execução.** A segunda transação bloqueia o processamento, verifica
  estado, token, tentativa e vigência da reserva, registra o início e
  busca autorização pelo Opt-in original. Após a espera pelo lock
  compartilhado, revalida a reserva. Cada tentativa captura do PostgreSQL
  uma única `referenciaRecebiveisEm` para a projeção e para avaliar todos
  os candidatos. A transação classifica os itens, grava o lote, marca
  `materializadaEm`, revalida autorização e reserva e confirma
  `CONCLUIDO` com a fotografia. O executor verifica o prazo novamente
  após a operação de conclusão e antes do retorno da transação.
- **Rejeição e falha.** Exceções atravessam o proxy `MANDATORY` e a
  execução sofre rollback integral antes de registrar o resultado.
  Uma terceira transação bloqueia novamente o processamento e só
  registra o diagnóstico com a reserva ainda vigente e o mesmo token e
  tentativa. Se a reserva expirou, o próximo polling faz a recuperação.
  A rejeição termina em `REJEITADO`. Uma falha recuperável programa novo
  processamento com backoff, ou termina em `FALHA_DEFINITIVA` quando
  esgotam as tentativas. Uma falha técnica definitiva encerra a tentativa.

`RepositorioAgenda` usa JDBC para obter as referências geradas pelo banco
na própria inserção, reservar trabalho com `SKIP LOCKED` e confirmar as
transições pela contagem de linhas afetadas. A inserção em lote usa
`INSERT … SELECT` e exige uma linha por item, com conferência de UUID e
CNPJ completo do Sacador, estado, token, tentativa e vigência da reserva.
Em `READ COMMITTED`, o lote e a conclusão confirmam juntos após a
revalidação do Opt-in original. Uma falha entre o primeiro INSERT e a
conclusão reverte todos os itens.

As consultas operam sobre os fatos persistidos da fotografia. A síntese da
Carteira calcula quantidade e Sacados distintos em uma instrução. A
leitura financeira recupera versão e itens juntos, inclusive para uma
Agenda vazia. O Java valida o JSONB e distingue legado, evidência inválida
e versão incompatível. Um mapeamento JPA para os itens teria de reproduzir
essas regras de leitura e as garantias do lote, com ganho ainda por
demonstrar.

Os identificadores atribuídos no recebimento permanecem estáveis. As
transições duráveis são registradas após o commit, sem incluir o token da
reserva, CNPJs, valores ou evidências.

## Materialização e próximos incrementos

Pertença à Agenda ativa, disponibilidade registral, saldo remanescente e
elegibilidade financeira são decisões independentes. Uma duplicata ativa
em aberto pertence. Uma ativa parcialmente liquidada, comprometida ou
bloqueada pode pertencer. Canceladas ou integralmente liquidadas ficam
fora quando a exclusão é comprovada. O catálogo configurado em
`signataria.disponibilidade` é a fonte simulada. A Agenda usa
`SIGNATARIA_LOCAL` da Escrituração como origem esperada e busca evidência
pela referência completa. O recorte por vencimento e valor de face é
aplicado antes da consulta de evidência. A avaliação confere identidade,
proveniência, origem, referência entre a Escrituração e a fotografia, e
validade com fim exclusivo. Os instantes da evidência devem ser
representáveis em microssegundos no PostgreSQL, preservando os fatos
sem arredondamento. Comprometimento confirmado em um título
cancelado ou integralmente liquidado torna a pertença indeterminada.

Evidência de pertença ausente, incompatível ou indeterminada em qualquer candidato
relevante gera rejeição explícita, sem retentativa para ausência no
catálogo estático. A conclusão com zero itens exige ausência de
candidatos relevantes ou exclusão comprovada de todos. A classificação
garante a situação `ATIVA` para os membros, que permanece implícita na
fotografia. A fotografia preserva
integralmente os fatos capturados, incluindo pagamento, comprometimento e
bloqueios pelo Sacador e por constrição judicial, além da identidade,
origem, versão, origem de Escrituração, referência temporal e validade.
Estados desconhecidos são preservados sem preenchimento favorável padrão.
A referência representa fatos da fotografia e a decisão de autorização
ocorre mais tarde, antes da conclusão. A fotografia concluída permanece
inalterada. Uma nova solicitação produz uma nova fotografia. Os fatos
capturados não garantem disponibilidade atual para contratação e não
reconstroem transações confirmadas posteriormente.

### Projeção estrutural da Carteira e Unidades

As consultas HTTP da 5.4.6.4 reutilizam a projeção da 5.4.6.2.

A consulta interna resolve o par `idAgenda`–`idCarteira` da Agenda
concluída pelo UUID e CNPJ completo do Financiador. Ela usa o Opt-in
original sob `FOR SHARE` e revalida a autorização após a leitura, na mesma
transação. Uma nova concessão mantém sua própria vigência e não
reabre acesso a fotografias de uma concessão anterior.

A Carteira lógica conserva sua referência e o instante
`referenciaRecebiveisEm`. Cada Unidade é identificada pelo CNPJ completo
do Sacador, CNPJ completo do Sacado e vencimento. O SQL agrupa os itens
da fotografia pelo Sacado e vencimento dentro do processamento, que
fixa o estabelecimento do Sacador. As chaves únicas da V9 asseguram
uma contribuição por duplicata nessa fotografia.

Os totais nominais somam o valor de face em reais com precisão de
centavos. Cada Unidade usa `SUM(NUMERIC)` e a Carteira soma os totais
das Unidades com `BigDecimal`, inclusive acima do limite de um item.
A busca exata por IUD usa a mesma fotografia e preserva os totais
integrais. A Escrituração atual e o catálogo de evidências ficam fora
do cálculo.

Uma Carteira vazia tem zero duplicatas e zero Unidades representadas.
Essa contagem descreve apenas os itens materializados. Unidades sem
duplicatas e eventuais efeitos registrais sobre elas ficam fora da
projeção. A consulta nominal permanece voltada a quantidades e valor de
face. As medidas comprovadas têm uma consulta interna própria.

### Fotografia financeira

Na 5.4.6.3, o worker existente materializa os itens e os documentos financeiros na mesma transação.
Na conclusão, a V10 registra `versao_financeira = 1` no processamento.
Pertença indeterminada continua rejeitando a Agenda. Insuficiência ou
contradição exclusivamente financeira permite concluir com a medida
marcada e sem quantia. [ADR 0008](adr/0008-imutabilidade-da-fotografia-financeira-da-agenda.md)

Um saldo positivo contradiz a exclusão baseada somente em quitação.
Saldo desconhecido e zero comprovado, sem fato de quitação, não alteram
por si sós a pertença.

| Fato ou medida | Evidência necessária |
| --- | --- |
| Saldo remanescente | `PRINCIPAL_REMANESCENTE`, principal ainda em aberto segundo a evidência da referência. Quantia explícita em BRL e centavos exatos, independente do valor de face. |
| Pagamento acumulado | `PRINCIPAL_PAGO`, montante de principal pago atestado até a referência. Quantia explícita em BRL e centavos exatos. A fotografia não reconstrói pagamentos ou estornos e não usa a diferença entre nominal e saldo como evidência. |
| Efeitos | Identidade do efeito, natureza, alvo e validade. O alvo é uma Duplicata ou uma Unidade com CNPJs completos e vencimento. O valor no escopo, quando comprovado, limita a soma das alocações registradas para o mesmo efeito. |
| Comprometimento e conjunto dos efeitos | Ambos usam `PRINCIPAL_REMANESCENTE`. Cada medida exige cobertura atestada do conjunto ativo pertinente, alocações válidas e quantia consolidada pela fonte. A soma das parcelas fornece um limite de consistência, pois parcelas sobrepostas podem atingir o mesmo saldo. |

As bases quantificam apenas principal. Juros, multas e outros encargos
ficam fora desses valores.

Quando os dois consolidados estão comprovados, o conjunto dos efeitos
deve estar entre o comprometimento e o comprometimento acrescido da soma
das alocações comprovadas dos demais efeitos, com limites inclusivos.
Se só houver comprometimentos, os dois valores devem coincidir.
Uma incompatibilidade entre as declarações torna ambas contraditórias.

O item do catálogo mantém a evidência categórica e aceita a declaração
financeira opcional `financeira`. A declaração tem identificador, mesma
origem e identidade do item, início inclusivo e fim exclusivo. A
declaração e a alocação à Duplicata exigem referência desde a emissão.
Um efeito de Unidade pode ser anterior à emissão e a alocação também
exige que o próprio efeito já exista. Exemplo para um item de catálogo
classificado como `PARCIALMENTE_LIQUIDADA`, com saldo e pagamento atestados.

```yaml
financeira:
  id: evidencia-financeira-exemplo
  referencia-em: 2026-12-09T12:00:00Z
  valida-ate: 2026-12-10T12:00:00Z
  pagamento: PARCIALMENTE_LIQUIDADA
  saldo-remanescente:
    moeda: BRL
    base: PRINCIPAL_REMANESCENTE
    quantia: 72.50
  pago-acumulado:
    moeda: BRL
    base: PRINCIPAL_PAGO
    quantia: 30.00
```

Neste exemplo, efeitos e consolidações ficam desconhecidos. Com ausência
atestada de efeitos, a fonte declara `efeitos: []`, cobertura
`COMPLETA` e quantia comprovada zero para cada consolidação aplicável.
A pertença e as medidas consideram também os fatos categóricos do item.

`ServicoAgenda.consultarCarteiraFinanceira` exige o Opt-in original,
identidade completa e revalidação transacional, como a consulta nominal.
A Carteira e suas Unidades representadas têm totais separados para saldo,
pagamento, comprometimento e conjunto dos efeitos. A contagem de itens
por estado acompanha cada total. Uma contradição prevalece sobre a
insuficiência. Somar exige que todos os itens tenham prova para a
medida. Uma fotografia nova e comprovadamente vazia tem total zero
para o recorte vazio. Uma fotografia legada usa o motivo
`FOTOGRAFIA_LEGADA`, inclusive quando vazia. Documento desconhecido da
V10 tem versão e motivo explícitos. Documento ausente em processo
versionado, inválido ou com versão incompatível gera inconsistência
técnica. A leitura valida a compatibilidade entre as medidas comprovadas
e as evidências categóricas persistidas, entre os dois consolidados e
entre alocações compartilhadas e o alcance atestado do efeito. Ela
preserva estados legítimos e usa somente os dados materializados.
Uma nova solicitação pode capturar fatos diferentes.

A V10 preserva V1 a V9 e a consulta nominal, sem preencher dados antigos.
A projeção cobre os membros da fotografia e o subconjunto de Unidades
que esses membros representam. A 5.4.6.4 expõe as bases e os totais com
nomes locais. A equivalência com campos públicos da B3 permanece sem
comprovação. A decisão de crédito permanece no Banco DUP e os fatos
históricos não garantem disponibilidade atual.

## Contrato HTTP local

As operações exigem perfil `local` e Bearer de Financiador provisionado
com UUID e CNPJ completo. `SIGNATARIA_LOCAL` identifica a Escrituração neste
cenário, e `SIGNATARIA_SIMULADA` identifica a autoridade da evidência. As
respostas da Agenda usam `Cache-Control: no-store`. O OpenAPI local fica em
`/v3/api-docs`.

| Operação | Sucesso e conteúdo |
| --- | --- |
| `POST /agnd/v1/agenda` | `202` com `data.idProcessamento` e `Location` para polling. O worker trata o comando depois do recebimento durável. |
| `GET /agnd/v1/agenda/processamento/{idProcessamento}` | `200` com `data.idProcessamento`, `data.status`, `data.dataHoraSolicitacao` e `meta.dataHoraConsulta`. O titular mantém acesso administrativo após perda da concessão. |
| `GET /agnd/v1/agenda` | `200` com a página de Agendas autorizadas em `data`, navegação em `links` e totais em `meta`. Estados `EM_PROCESSAMENTO` e `DISPONIVEL`, tipo `ONLINE`. |
| `GET /agnd/v1/agenda/{idAgenda}` | `200` para uma fotografia concluída com autorização vigente. `data.carteiraRecebiveis` pagina a Carteira lógica do estabelecimento, com `idCarteira`, `qtdDuplicatas`, `documentoSacador` e `documentosSacado`. |
| `GET /agnd/v1/agenda/{idAgenda}/carteira/{idCarteira}` | `200` com totais da fotografia inteira. Subconjunto local da 5.4.6.4. |
| `GET /agnd/v1/agenda/{idAgenda}/carteira/{idCarteira}/duplicatas` | `200` com até uma Duplicata por IUD e totais da Unidade representada. Subconjunto local da 5.4.6.4. |

O [Manual de Operações B3, v5.1, §§ 8.1.3, 8.2.1 e 8.2.6](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf)
documenta 36 caracteres em `idOptIn` no Opt-in, 37 em `idOptin` na
solicitação online e 36 na consulta histórica. O histórico da solicitação
online registra a mudança de 20 para 37. O POST local exige `idOptin` no
formato UUID de 36 caracteres emitido pelo Opt-in local, recebido como foi
emitido. A validação sintática antecede a resolução da referência e a
verificação transacional do beneficiário e da concessão. O consumo direto
da referência mantém a continuidade da jornada local.

O POST exige `aceiteTermosCondicoes: "S"`, nome com até 100 caracteres,
`abrangenciaAgenda: "DUPLICATAS_ATIVAS"` e
`identificacaoSacador.numeroDocumento` como CNPJ completo sem formatação.
`tipoDocumento`, quando enviado, deve ser `CNPJ`. Em `parametrosConsulta`,
o simulador aceita os objetos opcionais `periodoVencimentoDuplicatas` e
`faixaValorDuplicatas`. O manual marca ambos os limites como obrigatórios
dentro desses objetos. A API local aceita cada limite independentemente,
para expor a regra de domínio aprovada. Cada limite enviado é inclusivo.
A omissão deixa o respectivo lado aberto. Um objeto vazio deixa todo o
filtro aberto. Limites iguais selecionam aquela data ou valor exato e
intervalo invertido retorna `400`. Datas usam `AAAA-MM-DD`, e valores
de face são números JSON em reais, com precisão de centavos. O valor
`500.25` representa R$ 500,25. A decisão se aplica
somente a esses filtros. O schema oficial da API requer acesso ao pacote
e segue sem verificação.

O polling usa `PROCESSANDO` para pendência ou execução, `CONCLUIDO`
para conclusão e `ERRO` para rejeição ou falha definitiva. O envelope
publica o estado administrativo e não inclui `idAgenda` nem diagnóstico
interno. Uma tentativa com evidência insuficiente aparece como `ERRO`.

As consultas paginadas aceitam `pagina` e `tamanhoPagina`, com padrões
locais 1 e 20 e tamanho máximo 100. Os links de paginação contêm URIs
completas em `http://localhost:<porta local da Signatária>` e preservam
esses parâmetros. A origem segue o acesso HTTP do perfil local, com a porta
do conector. Os cabeçalhos `Host`, `Forwarded` e `X-Forwarded-*` não
definem o destino dos links. A listagem ordena por recebimento
e UUID interno decrescentes.
Filtra pela concessão original vigente antes de contar e paginar e observa
uma nova decisão a cada chamada. As datas de atualização da lista usam o
recebimento enquanto a Agenda está em processamento e a conclusão quando
fica disponível. No detalhe, a Carteira lógica ocupa a
primeira página inclusive para uma fotografia de zero duplicatas. A
quantidade vem dos itens persistidos e os documentos dos Sacados são
distintos. Páginas além do fim retornam coleção vazia com os totais reais.
Os metadados de paginação são inteiros na listagem e strings no detalhe,
conforme a descrição do manual para essas respostas.

A listagem consulta os comandos próprios numa instrução e adquire os locks
compartilhados das concessões distintas em ordem de UUID. A vigência é
avaliada num instante comum após obter os locks. A autorização define a
visibilidade de toda a página, incluindo os totais. A leitura de todos os
comandos candidatos antes de paginar é adequada ao volume local. Seu custo
cresce com o histórico do Financiador e o número de concessões distintas.
No detalhe, o lock da
concessão original cobre a leitura da fotografia e a revalidação final.
Uma revogação efetivada exclui a Agenda da lista e faz o detalhe retornar
`404`. O corpo desse erro é o mesmo de uma Agenda ausente ou alheia.

Os erros síncronos usam `application/problem+json` com `status` e
`title`. `400` indica entrada inválida ou parâmetro fora do subconjunto.
`401` indica credencial ausente ou inválida. `403` indica papel inadequado
ou, na admissão, concessão própria sem autorização vigente. `404` também
se aplica ao Opt-in ou ao processamento ausente ou alheio. `406` indica
representação incompatível, `415` mídia de entrada incompatível,
`500` falha interna e `503` indisponibilidade transitória.

### Consultas de Carteira

As duas rotas são o subconjunto local da Agenda ativa aprovado na 5.4.6.4.
As referências opacas `idAgenda` e `idCarteira` vêm da própria Agenda.
Cada consulta protege a composição nominal e financeira, e a revalidação,
com um único lock compartilhado no Opt-in original na mesma transação.
O Banco DUP consome essas rotas pelo [adapter RDE da 5.4.7](adapter-rde-banco-dup.md).
[ADR 0009](adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md)

| Campo ou regra | Projeção local |
| --- | --- |
| Resumo da Carteira | Objeto em `data.carteiraRecebiveis` com Sacador e detalhes. Contagem de Duplicatas e Unidades representadas e soma de `valor_face` em `valorNominalTotal`. Sem parâmetros de consulta. |
| Detalhe da Duplicata | `data` é uma lista de zero ou um item. A identificação do Sacado, o IUD, o vencimento e o valor de face vêm do item. `unidadeDuplicata` contém os totais de todos os membros da Unidade na fotografia. |
| Medidas financeiras | `saldoRemanescente`, `principalPago`, `principalComprometido` e `principalSobEfeitos`. Cada medida informa seu `estado`. Somente `COMPROVADO` publica `valor` em BRL com centavos exatos. |
| Metadados | Ambas as rotas informam `referenciaRecebiveisEm` da fotografia, `dataHoraConsulta` e `fotografiaFinanceira` com `LEGADA` ou `VERSIONADA`. |

O IUD é obrigatório na segunda rota. Usar `IdentificadorUnicoDuplicata`
com 20 dígitos, preservando zeros à esquerda. `dataVencimento`, quando
enviado, compara a data exata em `AAAA-MM-DD`. `pagina` e
`tamanhoPagina` seguem os padrões 1 e 20, com tamanho máximo 100. Parâmetros
duplicados, desconhecidos ou inválidos resultam em `400`. IUD fora da
fotografia ou vencimento divergente produzem `200` com `data: []`,
`totalRegistros: 0`, `totalPaginas: 0` e apenas `links.self`. Quando o
IUD corresponde e a página está além do fim, `data` continua vazia e os
totais de paginação são um. `first`, `last` e `prev` apontam para a
primeira página. Os links conservam os filtros e usam a origem local
confiável. Seleção e paginação somente limitam os itens devolvidos.

Exemplo de chamada após consultar o detalhe da Agenda:

```http
GET /agnd/v1/agenda/q7K2fN4mX6DdA9sY3wQp/carteira/c8L3gP5nY7EeB0tZ4xRr/duplicatas?IdentificadorUnicoDuplicata=00000000000000000001&pagina=1&tamanhoPagina=20
Authorization: Bearer <token local do Financiador>
```

Fotografia legada retorna `200` com valores nominais e medidas
desconhecidas sem `valor`. Uma fotografia versionada legível também
retorna `200` quando há insuficiência ou contradição por medida. Uma
fotografia versionada vazia tem contagens e medidas zero para o próprio
recorte. Corrupção, incompatibilidade de versão ou falha interna
retornam `500`, e indisponibilidade transitória retorna `503`, sem
totais parciais. Par incongruente, inexistente, alheio, não concluído,
revogado ou expirado tem o mesmo `404`.

Os totalizadores públicos de Duplicatas livres e comprometidas, os
enums públicos de disponibilidade e o inventário de UDs sem Duplicatas
emitidas ficam fora do subconjunto. O pagamento parcial e efeitos
simultâneos têm medidas próprias no recorte histórico. Os campos
de liquidação por evento, contratos e extensões exigem evidências
adicionais. O OpenAPI local documenta o subconjunto e distingue as
três variantes de medida. [Manual B3 v5.1, §§ 8.2.4–8.2.5](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=62) ·
[Portal RDE Agenda](https://developers.b3.com.br/api-details?Itemid=171&apiId=a640060b-0ce3-4e92-8821-c589da824e41&managerId=1&swaggerVersion=3.0&type=rest&usage=api)

### Jornada de exemplo

Use o Bearer do Financiador que obteve o UUID após o Informe de Opt-in e
a confirmação pelo Sacador. Habilite o [agendador local](#processamento-assíncrono)
e carregue evidência para as duplicatas candidatas.

```http
POST /agnd/v1/agenda
Authorization: Bearer <token local do Financiador>
Content-Type: application/json

{
  "data": {
    "idOptin": "4d7bb724-7098-463f-9cb2-2959be3b481e",
    "aceiteTermosCondicoes": "S",
    "nomeAgenda": "Agenda de dezembro",
    "abrangenciaAgenda": "DUPLICATAS_ATIVAS",
    "identificacaoSacador": {"tipoDocumento": "CNPJ", "numeroDocumento": "12ABC34501DE35"},
    "parametrosConsulta": {
      "periodoVencimentoDuplicatas": {"dataInicialVencimento": "2026-12-18"},
      "faixaValorDuplicatas": {"valorMaximoDuplicata": 500.25}
    }
  }
}
```

1. Guarde o `Location` da resposta `202`, por exemplo
   `/agnd/v1/agenda/processamento/q7K2fN4mX6DdA9sY3wQp`.
2. Faça GET nesse caminho com o mesmo Bearer. Aguarde `data.status` igual a
   `CONCLUIDO`. `ERRO` encerra a tentativa observável.
3. Faça `GET /agnd/v1/agenda?pagina=1&tamanhoPagina=20`. Localize o item
   pelo `idProcessamento` e guarde seu `idAgenda` quando `DISPONIVEL`.
4. Faça `GET /agnd/v1/agenda/{idAgenda}`. Leia a Carteira e seus
   documentos em `data.carteiraRecebiveis[0]`.
5. Após Opt-out efetivado, o GET do processamento próprio continua
   retornando o estado administrativo. A Agenda desaparece da lista e
   o detalhe retorna `404`.

[Opt-in e processamento durável](opt-in-rde.md) · [Escrituração e IUD local](escrituracao-manual.md#identificador-único-da-duplicata--entrega-5442)
