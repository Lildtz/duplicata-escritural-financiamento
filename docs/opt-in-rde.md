# Opt-in RDE para Agenda Online

A Signatária simula o Opt-in para um Agente Financiador específico e um Sacador pessoa jurídica local. O subconjunto cobre CNPJ completo, Agenda ativa, sem recorrência, sem seleção de Sacados, vigência explícita e confirmação expressa. As entregas 5.4.3.1 e 5.4.3.2 estabelecem o domínio de Registro, sua persistência e a identidade local dos participantes. A 5.4.3.3 acrescenta o Informe assíncrono durável pelo Financiador. A 5.4.3.4 usa a mesma fila para confirmação e recusa pelo Sacador e Opt-out pelo Sacador ou pelo Financiador beneficiário. As entregas 5.4.3.5.1 e 5.4.3.5.2 especificam e disponibilizam os sete contratos HTTP locais descritos abaixo. O contrato de `consultarecebiveis` mantém seus consumidores e suas autorizações têm ciclo de vida próprio.

## Referências e nível de evidência

| Referência oficial | Versão, data e trechos usados |
|---|---|
| Manual de Operações de Duplicata Escritural da B3 (MO) | V5.1, 03/08/2026. Histórico, pp. 5–6, integração e autenticação, §§ 5–6, pp. 15–17, §§ 8.1.1–8.1.6, pp. 51–55, §§ 8.2.1–8.2.2, pp. 59–61, e § 8.3.4, pp. 82–83. [Manual de Operações](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=50) |
| Manual de Normas de Duplicata Escritural da B3 (MN) | Vigente desde 30/06/2026 na edição consultada. Arts. 39–40, pp. 27–28, art. 50, p. 36, e art. 54, p. 38. [Manual de Normas](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf#page=27) |
| Catálogo de APIs da B3 | Famílias RDE Opt-In, Gerenciamento de Opt-in pelo Sacador, Consulta de Processamentos e Agenda, listadas como `1.0.0-rc1`. A consulta foi ao catálogo público. Os schemas exigiam acesso ao pacote e ficaram sem verificação. [Catálogo de APIs](https://developers.b3.com.br/apis?tag=DUPLICATA+ESCRITURAL) |
| Resolução BCB nº 339 | 24/08/2023, texto consolidado consultado com atualização de 29/12/2025. Arts. 26, III, e 30, § 1º, III. [Resolução BCB nº 339](https://www.bcb.gov.br/estabilidadefinanceira/exibenormativo?numero=339&tipo=Resolu%C3%A7%C3%A3o+BCB) |
| Convenção de Duplicatas Escriturais | Edição de 29/11/2024. §§ 5.9 e 6.3–6.6, a partir da p. 158 do PDF. [Convenção](https://www.bcb.gov.br/content/estabilidadefinanceira/spb_docs/convencoes/Conven%C3%A7%C3%A3o%20entre%20Entidades%20Registradoras%2C%20Deposit%C3%A1rios%20Centrais%20e%20Escrituradores%20-%20Duplicatas%20Escriturais.pdf#page=158) |

As tabelas de referência registram nomes e valores documentados no MO. A seção HTTP descreve as decisões aprovadas para o simulador. O catálogo público indica o pacote de acesso necessário para consultar os schemas. A OpenAPI local descreve a interface da Signatária simulada.

## Operações de referência

| Operação | Papel do subconjunto | Semântica e referência no MO |
|---|---|---|
| `POST /opt/v2/opt-in/sacador` | Financiador | Informe assíncrono da autorização. § 8.1.1, pp. 51–52. |
| `GET /opt/v1/opt-in/consulta/{numeroDocumento}` | Financiador ou Sacador, conforme sua identidade | Consulta síncrona dos Opt-ins por documento. A tabela lista filtros como `tamanhoPagina`, `idProcessamento` e `codigoAutorizacao`. § 8.1.2, pp. 52–53. |
| `GET /opt/v1/opt-in/sacador/{idOptIn}` | Sacador | Consulta síncrona individual. § 8.1.3, pp. 53–54. |
| `PATCH /sacador/v1/sacador/opt-in/{idOptIn}/aceite` | Sacador | Confirmação ou recusa assíncrona. O MO indica janela de 24 horas. § 8.1.4, p. 54. |
| `PATCH /sacador/v1/sacador/opt-in/{idOptIn}/opt-out` | Sacador | Cancelamento assíncrono sujeito aos impedimentos aplicáveis. § 8.1.5, pp. 54–55. |
| `PATCH /opt/v1/financiador/opt-in/{idOptIn}/opt-out` | Financiador | Cancelamento assíncrono pelo beneficiário. § 8.1.6, p. 55. |
| `GET /solicitacao/v1/processamentos` | Financiador | Consulta genérica indicada para acompanhamento. O MO rotula a operação como assíncrona. A correlação exata por comando segue aberta. Histórico da v4.13 e § 8.3.4, pp. 82–83. |
| `POST /agnd/v1/agenda` | Financiador | Solicitação assíncrona de Agenda Online. A tabela exige `idOptin` para identificar o Opt-in validado. § 8.2.1, pp. 59–61. |

## Identificadores, campos e estados documentados

| Informação | Contrato descrito no MO |
|---|---|
| Partes | O informe traz `dadosInteressado` e `dadosSacador`. O subconjunto usa CNPJ completo e `indicadorCnpjBase=N`. O adaptador verifica a correspondência do documento de negócio com a identidade autenticada. § 8.1.1. |
| Anuência | `codigoAutorizacao` (String de comprimento 40 na tabela), `dataAutorizacao` (data) e `parametrosOptIn`. O código identifica a autorização informada. § 8.1.1. |
| Escopo e vigência | A requisição descreve `abrangenciaAgenda=ATIVA` e `frequenciaAgenda=SEM_RECORRENCIA` para o subconjunto. `vigenciaOptin` com `dataInicioVigencia` e `dataFimVigencia` consta como opcional no MO e é explícita no subconjunto local. `dadosSacadosAbrangidos` é opcional. As respostas listam `ATIVAS`, `ENCERRADAS` e `TODAS` e grafam as datas como `dataInicialVigencia` e `dataFinalVigencia`. §§ 8.1.1–8.1.3. |
| Opt-in | `idOptIn` é a referência externa na consulta individual e nos comandos. As consultas descrevem `statusOptIn` com `PENDENTE_APROVACAO`, `PRE-CONFIRMADO`, `APROVADO_SACADOR`, `RECUSADO_SACADOR`, `CANCELADO_SACADOR`, `CANCELADO_FINANCIADOR` e `VENCIDO`. §§ 8.1.2–8.1.6. |
| Manifestação | `aceiteRecusaOptin` aceita `ACEITAR` ou `RECUSAR`. A tabela lista `NAO_AUTORIZADO` e `PARAMETROS_INCORRETOS` para `motivoRecusaOptin`. § 8.1.4. |
| Processamento | Os recibos de Opt-out descrevem `idProcessamento`, `dataHoraProcessamento` e `meta.requestDateTime`. A consulta genérica lista, como exemplos de filtro, `EM_PROCESSAMENTO` (1), `NAO_PROCESSADO` (2), `PROCESSADO_PARCIAL` (3) e `PROCESSADO_COMPLETO` (4). A consulta prevê `idUnicosolicitacao` em caso de sucesso. §§ 8.1.5–8.1.6, 8.3.4. |

## Fluxo e políticas internas

1. O Financiador autenticado informa uma anuência específica. O agregado nasce pendente após receber evidência simulada e independente que vincula código, data, partes e parâmetros. O código de autorização identifica a anuência e pode aparecer em vários informes.
2. O Sacador correspondente aceita ou recusa. O domínio recebe o instante do informe, o limite da manifestação, os instantes da manifestação e da efetivação e os limites da vigência. A manifestação vale no intervalo `[informe, limite)`. O efeito ocorre a partir da manifestação e antes do fim da vigência, inclusive quando a manifestação foi tempestiva e o efeito acontece após seu limite. A data da anuência deve ser anterior ou igual à data UTC do informe. Esses limites são políticas internas até a confirmação do contrato.
3. O domínio usa `PENDENTE`, `APROVADO`, `RECUSADO` e `CANCELADO`. Ele distingue aprovação efetivada, processamento e acesso à Agenda. A autorização exige aprovação já efetivada, vigência `[início, fim)`, beneficiário exato, Sacador com UUID e CNPJ completo correspondentes, abrangência compatível e ausência de cancelamento efetivado. O vencimento é avaliado no instante recebido. O UUID interno e a identidade externa opaca são campos separados.
4. O cancelamento efetivado encerra o acesso naquele instante. Para o Sacador, a evidência de ausência de impedimento deve corresponder ao Financiador, à raiz do CNPJ do Sacador e, por política interna, ao instante exato da efetivação. Um impedimento comprovado abrange as filiais da raiz correspondente. Informação ausente ou indeterminada impede o cancelamento pelo Sacador. O Financiador beneficiário pode cancelar pela própria operação. A retomada de acesso exige novo Opt-in. [Manual de Normas, arts. 39–40, 50 e 54](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf#page=27)

O subconjunto adia pré-confirmação, recorrência, Agenda histórica, acesso por CNPJ base ou por Sacados selecionados, Opt-in de Titular, intermediação, ciclo de contratos e materialização de Agenda. A entrada HTTP e os comandos RDE estão disponíveis no perfil `local`.

## Persistência e identidade local

- A migration `V4__opt_in_rde.sql` cria `escrituradora.opt_in_rde`. A linha conserva os dados imutáveis do informe e os campos da anuência efetivamente recebida em grupos distintos. Ela registra o resultado, o motivo e os instantes da manifestação, além do autor e do instante do cancelamento. Estado e vigência efetiva são calculados no domínio. A referência externa é opaca e única quando preenchida. O código de autorização pode se repetir. A migration cria apenas a tabela nova, sem copiar autorizações ou exigir vínculo histórico com o cadastro do Sacador.
- A inclusão, as buscas convencionais e a atualização do Opt-in usam Spring Data JPA e uma entidade interna mapeada sobre a tabela existente. O agregado valida as identidades, a anuência e a cronologia dos fatos na reconstituição. Cancelamentos persistidos antes da V6 continuam legíveis e preservam autor e instante. A origem e a situação da evidência usada nesses atos históricos não foram registradas.
- Cada leitura preserva a versão original e desvincula a entidade do contexto para que a próxima leitura consulte o banco. A atualização confere a versão lida e usa `@Version` para detectar disputas até a escrita. O `flush` precede a conclusão do comando via JDBC na mesma transação. Uma falha na conclusão reverte também o efeito do Opt-in.
- O filtro local resolve o Sacador pelo UUID do token no cadastro existente e entrega o CNPJ completo da fotografia. Para o Financiador, configure `financiador-cnpj` junto a `financiador-id` e `sha256` no item de `signataria.autenticacao-local.tokens`. O provisionamento valida e canoniza CNPJ numérico ou alfanumérico e rejeita vínculos conflitantes de UUID e documento. Um token legado sem CNPJ continua autenticando o Financiador pelo UUID nas operações legadas e fica sem documento apto ao Opt-in RDE, inclusive quando outro token do mesmo UUID tem documento. O recebimento interno usa esses principais autenticados e reconfirma o cadastro habilitado do Sacador pelo UUID e CNPJ completo.
- O repositório mantém `TIMESTAMPTZ(6)`. Instantes de gravação com fração de microssegundo são rejeitados antes da escrita. O worker normaliza seus instantes antes da decisão. O Opt-out pelo Sacador vincula a evidência ao mesmo instante usado no efeito. A comparação do domínio mantém as fronteiras inclusivas e exclusivas e o corte no instante do cancelamento.

## Processamento interno dos comandos

Cada recebimento grava um processamento em `escrituradora.processamento_opt_in` e retorna seu UUID interno depois do commit. A V5 registrou os Informes. A V6 preserva seus dados, estados, reservas, tentativas, resultados e diagnósticos. A restrição de unicidade do UUID previsto aplica-se à criação pelo Informe. Alterações usam uma chave estrangeira para o Opt-in existente e aceitam comandos distintos para o mesmo alvo. A V6 valida os campos por operação, exige motivo de recusa e verifica a coerência de estado, resultado e diagnóstico. Autorizações legadas continuam em seu fluxo próprio.

| Comando | Solicitante e efeito |
|---|---|
| Informe | Financiador autenticado com documento provisionado. O Informe resolve um Sacador local habilitado. Uma anuência independente e compatível permite criar um Opt-in pendente com o UUID previsto, que permanece estável entre tentativas. |
| Confirmação | Sacador do Opt-in, com UUID e CNPJ completo conferidos no cadastro. Aplica `OptIn.aprovar` ao agregado pendente. |
| Recusa | Mesmo papel e vínculo da confirmação. Aplica `OptIn.recusar` com `NAO_AUTORIZADO` ou `PARAMETROS_INCORRETOS`. |
| Opt-out pelo Sacador | Sacador do Opt-in, com o mesmo vínculo de cadastro. Aplica `OptIn.cancelarPeloSacador` a um Opt-in aprovado mediante ausência comprovada de impedimento para a raiz do Sacador e o Financiador beneficiário. |
| Opt-out pelo Financiador | Financiador beneficiário com UUID e CNPJ completo correspondentes. Aplica `OptIn.cancelarPeloFinanciador` a um Opt-in aprovado. A consulta de impedimento é específica do Sacador. |

O tipo do comando identifica o papel do solicitante. As colunas de partes guardam a identidade conferida do ator e a da contraparte. O recebimento valida papel, vínculo com o alvo e estrutura do comando. Um alvo inexistente ou indisponível ao principal produz o mesmo erro interno. O worker decide sobre estado, prazos e evidências com os dados atuais. Recusa e cancelamento encerram o ciclo da concessão. Uma nova concessão exige outro Opt-in.

| Estado interno | Comportamento |
|---|---|
| `PENDENTE` | Comando aguardando o instante elegível, inclusive após falha recuperável. |
| `EM_EXECUCAO` | Reserva exclusiva, com número de tentativa e instante de expiração. |
| `CONCLUIDO` | Efeito e resultado gravados na mesma transação. O Informe é vinculado ao Opt-in criado. As alterações conservam o alvo e o instante da efetivação. Uma aprovação efetivada autoriza acesso apenas durante a vigência e até o cancelamento. |
| `REJEITADO` | Regra de negócio rejeitada com diagnóstico interno. Estado terminal. |
| `FALHA_DEFINITIVA` | Falha técnica definitiva ou orçamento de tentativas esgotado. Estado terminal. |

O agendador seleciona até uma linha por ciclo com `FOR UPDATE SKIP LOCKED`, na ordem do instante elegível, recebimento e UUID. A reserva vencida é recuperável a partir do instante de expiração. A recuperação agenda nova tentativa ou encerra a falha conforme o orçamento. O worker bloqueia a linha e verifica a titularidade pelo número da tentativa e pela janela da reserva. Confere a reserva antes dos efeitos, antes da conclusão e novamente após a escrita do resultado. O SQL de conclusão também verifica a tentativa e o limite da reserva. A transação mantém o bloqueio até o commit. Uma reexecução de comando terminal deixa o resultado e o agregado intactos.

Cada tentativa de alteração carrega novamente o Opt-in. O `UPDATE` condicionado à versão protege o agregado quando duas reservas válidas disputam o mesmo alvo. Um conflito otimista reverte a transação e consome uma tentativa. A retentativa relê o estado, aplica novamente as regras e pode rejeitar o comando caso o efeito vencedor o tenha invalidado. O diagnóstico de rejeição ou falha é gravado em transação posterior ao rollback e exige reserva vigente. Se o processo cair ou a reserva expirar antes disso, outro ciclo pode recuperá-la.

`RepositorioProcessamentoOptIn` usa JDBC para gravar o comando e obter,
em um `INSERT … RETURNING`, a referência pública gerada pelo banco e o
instante persistido do recibo. A fila usa `FOR UPDATE SKIP LOCKED` para
selecionar o próximo comando disponível e `FOR UPDATE` para bloquear a
linha antes de verificar a reserva. Reserva, conclusão e resultado usam
atualizações condicionadas ao estado e à tentativa esperados. A conclusão
também exige reserva vigente. Cada atualização deve afetar exatamente uma
linha. O efeito no agregado e a conclusão do comando confirmam juntos.

A consulta do solicitante projeta o recibo e a referência do Opt-in
resultante em uma instrução. Uma adoção de JPA exigiria um mapeamento
próprio para a tabela de comandos. A seleção com `SKIP LOCKED` e o
recebimento com `RETURNING` conservariam o SQL específico do PostgreSQL.

### Fontes locais e auditoria

Provisione `signataria.opt-in.anuencias[n]` com `financiador-id`, `financiador-cnpj`, `sacador-id`, `sacador-cnpj`, `codigo-autorizacao`, `data-autorizacao`, `abrangencia=AGENDA_ATIVA`, `inicio-vigencia` e `fim-vigencia`. A busca usa as identidades completas e o código. A execução confere data e parâmetros. Catálogo vazio leva à rejeição por anuência ausente.

Provisione `signataria.opt-in.impedimentos[n]` com `financiador-id`, `financiador-cnpj`, `sacador-cnpj-origem`, `situacao`, `referencia`, `valido-desde` e `valido-ate`. Use referências fictícias identificáveis e limites UTC representáveis em microssegundos. Cada item representa a situação apurada para uma raiz inteira no intervalo `[valido-desde, valido-ate)`. O CNPJ de origem é completo e pode pertencer a outra filial da mesma raiz. A verificação de acesso à Agenda continua usando o CNPJ completo do Sacador autorizado.

O catálogo admite `AUSENCIA_COMPROVADA`, `IMPEDIMENTO_COMPROVADO` ou `INDETERMINADA`. O worker pede uma avaliação para o instante confiável da tentativa. O catálogo emite evidência somente quando o fato provisionado cobre esse instante. Catálogo vazio, chave ausente ou fato fora do intervalo produzem ausência de evidência. Evidência ausente, incompatível, indeterminada ou impeditiva produz rejeição com diagnóstico interno. Os dois catálogos são imutáveis após a inicialização e rejeitam chaves duplicadas. Para impedimentos, a chave é Financiador e raiz do Sacador. Instâncias que compartilham a fila usam os mesmos catálogos, políticas e autoridade temporal PostgreSQL. A fonte simula fatos provisionados e tem alcance restrito a eles.

A evidência favorável é registrada na linha do processamento concluído. O registro guarda situação, instante de avaliação e referência com prefixo `catalogo-local:`. O mesmo registro vincula o processamento, o alvo e as partes conferidas. A raiz resulta do CNPJ canônico do Sacador guardado nessa linha. O worker verifica igualdade com o Financiador, a raiz e o instante retornados antes de gravar. O cancelamento, a auditoria e a conclusão confirmam juntos na mesma transação PostgreSQL. Uma falha reverte os três. Rejeições conservam o diagnóstico da decisão. Para cancelamentos anteriores à V6, a auditoria histórica se limita a autor e instante.

### Relógio e operação

O PostgreSQL fornece os instantes operacionais via `clock_timestamp()`,
normalizados a microssegundos. O recebimento é capturado na transação de
admissão antes das leituras do comando. O recebimento original do Informe
fixa a janela de manifestação de 24 horas. O Informe exige que tanto a
janela quanto a vigência permaneçam abertas nas verificações de execução
e conclusão. A confirmação e a recusa preservam o instante da
manifestação recebida em todas as tentativas. A manifestação é válida
em `[informe, limite)`. Uma manifestação tempestiva pode ser efetivada
depois da janela, desde que respeite o fim exclusivo da vigência e as
demais invariantes.

O worker verifica a reserva após bloquear o processamento. No Opt-out,
captura a efetivação após o lock exclusivo do Opt-in e usa esse instante
para decidir o cancelamento e vincular a evidência do Sacador, quando
exigida. As revalidações da tentativa preservam os seus limites antes dos
efeitos e antes da conclusão da transação. Cancelamento, auditoria e
resultado tornam-se visíveis juntos após o commit.
[ADR 0010](adr/0010-autoridade-temporal-distribuida-da-signataria.md)

No Worker com perfil `local`, habilite o agendador com `signataria.opt-in.processamento.habilitado=true`. O agendador nasce desabilitado. O polling padrão é de `1s`, com reserva de `60s`, timeout transacional de `10s` e até três tentativas. Os atrasos padrão são de `5s` e `30s` (`espera-segunda-tentativa` e `espera-terceira-tentativa`). Logs correlacionam os eventos pelo tipo de comando, UUID interno e número de tentativa. Estados, diagnósticos, identificadores internos e políticas temporais pertencem ao simulador.

## Interface HTTP da Signatária simulada

As seis rotas de Opt-in e Opt-out acima seguem os métodos e caminhos do MO §§ 8.1.1–8.1.6. A sétima é a consulta genérica de processamento do § 8.3.4, cujo histórico v4.13 menciona aplicação a várias funcionalidades. A semântica de leitura imediata, a permissão do Sacador para seus próprios comandos e o envelope de acompanhamento são decisões locais. A consulta específica de processamento de Agenda (§ 8.2.2) tem outro escopo.

| Operação | Titularidade e resposta local |
|---|---|
| `POST /opt/v2/opt-in/sacador` | Financiador provisionado. `dadosInteressado` deve ser o próprio documento autenticado. O Sacador informado deve estar habilitado localmente. Retorna `202` após gravar o comando. |
| `GET /opt/v1/opt-in/consulta/{numeroDocumento}` | Financiador ou Sacador pelo próprio CNPJ. Retorna `200` com a página do conjunto visível. O Financiador pode delimitar a contraparte por `cnpjSacador`. |
| `GET /opt/v1/opt-in/sacador/{idOptIn}` | Sacador titular. Retorna `200` com `data` como objeto, `numeroDocumentoFinan` e `meta.dataHoraProcessamento` do Informe original. |
| `PATCH /sacador/v1/sacador/opt-in/{idOptIn}/aceite` | Sacador titular. Retorna `202` para `ACEITAR` sem motivo ou `RECUSAR` com motivo `NAO_AUTORIZADO` ou `PARAMETROS_INCORRETOS`. |
| `PATCH /sacador/v1/sacador/opt-in/{idOptIn}/opt-out` | Sacador titular, corpo vazio. Retorna `202`. O worker apura impedimento. |
| `PATCH /opt/v1/financiador/opt-in/{idOptIn}/opt-out` | Financiador beneficiário, corpo vazio. Retorna `202`. O worker aplica o cancelamento pelo beneficiário. |
| `GET /solicitacao/v1/processamentos?idProcessamento={id}` | Solicitante original, verificado por tipo do comando, papel, UUID e CNPJ completo. Retorna `200` com array de zero ou um item. A contraparte pode consultar o Opt-in conforme seu papel. A leitura do recibo é restrita ao solicitante. |

Use `Authorization: Bearer <token-local>`. Financiador RDE exige documento provisionado. CNPJ é uma string canônica de estabelecimento, numérica ou alfanumérica com dígitos verificadores válidos. Na entrada HTTP o documento completo tem 14 caracteres. Os comandos com JSON exigem `Content-Type: application/json`. GETs e Opt-outs têm corpo vazio. Os endpoints emitem `Cache-Control: no-store`. `401` inclui `WWW-Authenticate: Bearer`. A autenticação por token opaco é local. O MO §§ 5–6 descreve a integração e autenticação da B3.

O Informe exige `ATIVA`, `N` para `indicadorCnpjBase`, `SEM_RECORRENCIA` e datas explícitas. A frequência obrigatória segue a tabela de § 8.1.1. O histórico v4.2 menciona remoção do campo, e o schema oficial permanece inacessível nesta revisão. A obrigatoriedade da vigência é local. A interface rejeita CPF, raiz como parâmetro de escopo, seleção de Sacados, campos extras, propriedades duplicadas, coerção de tipos, `null` explícito, recorrência e abrangências além do subconjunto.

### Exemplos locais

Os exemplos abaixo descrevem o transporte do simulador. Os manuais públicos fornecem tabelas e exemplos pontuais de data e hora.

#### Informe

```json
{
  "data": {
    "dadosInteressado": {"tipoDocumento": "CNPJ", "numeroDocumento": "11222333000181"},
    "codigoAutorizacao": "OPTIN-DEMO-001",
    "dataAutorizacao": "2026-12-07",
    "parametrosOptIn": {
      "dadosSacador": {"tipoDocumento": "CNPJ", "numeroDocumento": "12ABC34501DE35", "indicadorCnpjBase": "N"},
      "abrangenciaAgenda": "ATIVA",
      "frequenciaAgenda": "SEM_RECORRENCIA",
      "vigenciaOptin": {"dataInicioVigencia": "2026-12-08", "dataFimVigencia": "2026-12-10"}
    }
  }
}
```

#### Confirmação e recusa

```json
{"data":{"aceiteRecusaOptin":"ACEITAR"}}
```

```json
{"data":{"aceiteRecusaOptin":"RECUSAR","motivoRecusaOptin":"PARAMETROS_INCORRETOS"}}
```

Recibo `202` com `Location: /solicitacao/v1/processamentos?idProcessamento=q7K2fN4mX6DdA9sY3wQp`. Informe e aceite reutilizam o envelope descrito para Opt-out por decisão local. Os dois horários do recibo vêm da mesma gravação durável.

```json
{
  "data": {"idProcessamento": "q7K2fN4mX6DdA9sY3wQp", "dataHoraProcessamento": "2026-12-08T15:00:00Z"},
  "meta": {"requestDateTime": "2026-12-08T15:00:00Z"}
}
```

#### Processamento do Informe concluído

```json
{
  "data": [{
    "idProcessamento": "q7K2fN4mX6DdA9sY3wQp",
    "tipoSolicitacao": "OPT_IN",
    "status": "4",
    "dataHoraCriacao": "2026-12-08T15:00:00Z",
    "dataHoraConclusao": "2026-12-08T15:00:01Z",
    "idUnicosolicitacao": "4d7bb724-7098-463f-9cb2-2959be3b481e"
  }]
}
```

#### Listagem após a criação do Opt-in

```json
{
  "data": [{
    "numeroDocumentoFinanciador": "11222333000181",
    "idOptIn": "4d7bb724-7098-463f-9cb2-2959be3b481e",
    "parametrosOptIn": {
      "dataAutorizacao": "2026-12-07", "codigoAutorizacao": "OPTIN-DEMO-001",
      "statusOptIn": "PENDENTE_APROVACAO", "descricaoStatus": "Pendente de aprovação",
      "indicadorCnpjBase": "N", "frequenciaAgenda": "SEM_RECORRENCIA", "abrangenciaAgenda": "ATIVAS",
      "vigenciaOptIn": {"dataInicialVigencia": "2026-12-08", "dataFinalVigencia": "2026-12-10"}
    }
  }],
  "meta": {"requestDateTime": "2026-12-08T15:00:02Z", "totalPaginas": 1, "tamanhoPagina": 20, "pagina": 1, "totalRegistros": 1}
}
```

No detalhe, `data` é o objeto do item, com `numeroDocumentoFinan` no lugar de `numeroDocumentoFinanciador`. O metadado do detalhe é `{"dataHoraProcessamento":"2026-12-08T15:00:00Z"}`. Preservam-se também `ATIVA` na entrada e `ATIVAS` na saída, `vigenciaOptin` e `vigenciaOptIn`, `dataInicioVigencia` e `dataInicialVigencia`, `dataFimVigencia` e `dataFinalVigencia`.

### Referências públicas e paginação

V7 atribui ao processamento uma referência pública aleatória de 20 caracteres no alfabeto `[A-Za-z0-9_-]`, única e sensível a caixa. A geração usa UUID aleatório e codificação Base64 URL no PostgreSQL. A restrição única impede o reaproveitamento em caso de colisão. O recibo só sai após a transação de recebimento. Reserva e retentativa preservam a referência. A identidade interna continua UUID.

O worker atribui `idOptIn` público de 36 caracteres em formato UUID ao criar o agregado. A referência difere do UUID interno e fica visível junto à conclusão do Informe. O Sacador pode descobri-la antes de qualquer solicitação de Agenda. O MO informa 36 caracteres em §§ 8.1.2–8.1.3 e 37 no campo `idOptin` de § 8.2.1. Há também tensão entre o momento de preenchimento descrito nas consultas e a exigência da referência para solicitar Agenda. O formato, o momento da atribuição e a correlação por `idUnicosolicitacao` são decisões locais. O caminho aceita referência opaca de 1 a 37 caracteres URI não reservados, com comparação sensível a caixa e proteção contra segmentos de navegação. A V7 preenche referências históricas ausentes, preserva as existentes e interrompe a migração se encontrar referência incompatível com o caminho.

A listagem aceita `pagina` e `tamanhoPagina`, com padrões 1 e 20 e máximo de 100 registros. `idProcessamento` restringe ao Informe concluído do Financiador autenticado. `cnpjSacador` restringe pelo estabelecimento exato. `codigoAutorizacao` compara o código textual, `dataFinal` compara a data civil final, e `razaoSocialSacador` compara o nome local atual sem diferença de caixa. `frequencia` aceita `SEM_RECORRENCIA` e `abrangencia` aceita `ATIVA`. A grafia do filtro de abrangência, a entrada `pagina` e a semântica de nome e ordenação são decisões locais. Parâmetros desconhecidos ou duplicados são rejeitados.

Autorização e filtros precedem contagem e paginação. A ordem é `informado_em DESC, id DESC`. Uma instrução SQL compartilha o snapshot entre página e totais. Páginas além do fim retornam `data: []` e os totais reais. Cada GET observa seu próprio snapshot. O item da listagem não inclui o CNPJ do Sacador. O [adapter do Banco DUP](adapter-rde-banco-dup.md) exige o filtro `cnpjSacador` e preserva os múltiplos Opt-ins do estabelecimento.

A listagem mantém a CTE via JDBC. A contagem é a linha de origem de um
`LEFT JOIN` com a página, o que preserva o total real até quando o
`OFFSET` deixa a página sem itens. O extrator JDBC distingue essa linha
sem Opt-in e reconstrói os itens e o total diretamente do mesmo resultado.
Uma projeção nativa via JPA seria possível com mapeamento específico para
essa linha, sem eliminar a CTE. A consulta do recibo conserva a projeção
JDBC para ler o estado do comando e sua referência resultante na mesma
instrução.

Em Java, `ProcessamentoOptIn.Tipo.papel()` define os tipos de recibo consultáveis pelo papel autenticado. A consulta JDBC exige o tipo permitido, a referência, o UUID e o CNPJ completo do solicitante. A referência do Opt-in resultante só aparece após a conclusão do comando.

### Estados, erros e repetição

O Opt-in projeta `PENDENTE_APROVACAO`, `APROVADO_SACADOR`, `RECUSADO_SACADOR`, `CANCELADO_SACADOR`, `CANCELADO_FINANCIADOR` e `VENCIDO`. O motivo textual distingue aprovação com vigência futura e pendência com janela de manifestação encerrada. Fim da vigência projeta `VENCIDO` para pendente ou aprovado. Recusa e cancelamento preservam os estados históricos. A listagem e o detalhe usam um instante do PostgreSQL por resposta para projetar estado e descrição. A interpretação das datas civis continua em `America/Sao_Paulo`.

No acompanhamento, `status` opcional aceita as strings `"1"` a `"4"`. Pendente e em execução projetam `"1"`, rejeitado ou falha definitiva projetam `"2"`, e concluído projeta `"4"`. O simulador admite `"3"` como filtro, com resultado vazio. Processamento próprio com filtro divergente devolve também `data: []`. `tipoSolicitacao` identifica `OPT_IN`, `CONFIRMACAO_OPT_IN`, `RECUSA_OPT_IN`, `OPT_OUT_SACADOR` ou `OPT_OUT_FINANCIADOR`. `dataHoraConclusao` só aparece no terminal, `idUnicosolicitacao` só no sucesso e `resultado` só no resultado adverso. Recusa efetivada é sucesso da execução.

Falhas síncronas usam `application/problem+json` com `status` e `title` fixos. Entrada inválida retorna `400`, credencial inválida `401`, acesso negado `403`, recurso ausente ou alheio `404`, representação incompatível `406`, mídia incompatível `415`, falha inesperada `500` e indisponibilidade transitória `503`. O `404` de objeto alheio usa o mesmo corpo de ausência. Rejeições após recibo aparecem como `200` no acompanhamento, com motivo local `ANUENCIA_NAO_VALIDADA`, `PARTICIPANTE_INDISPONIVEL`, `DADOS_NAO_VALIDOS`, `OPERACAO_NAO_PERMITIDA`, `PRAZO_DE_MANIFESTACAO_ENCERRADO`, `VIGENCIA_ENCERRADA` ou `CANCELAMENTO_NAO_PERMITIDO`. Falhas terminais usam `FALHA_TECNICA` com `PROCESSAMENTO_INDISPONIVEL`. A política mantém detalhes de reserva, evidência e diagnóstico interno fora do transporte.

A entrada, a projeção e o filtro de vigência civil usam a mesma conversão em Java com `America/Sao_Paulo`. O início é o primeiro instante da data inicial e o limite exclusivo é o primeiro instante do dia após a data final. Para exibir a data final, a projeção subtrai um microssegundo do fim exclusivo antes da conversão. Para filtrar por `dataFinal`, Java calcula os limites e o SQL seleciona fins de vigência posteriores ao início desse dia e até o início do dia seguinte, inclusive. Isso preserva o filtro para registros históricos com horário arbitrário. Instantes HTTP usam UTC RFC 3339 com segundos, truncados para exibição. O domínio mantém microssegundos, a janela de manifestação e o corte de acesso na efetivação. O MO descreve o Opt-out como assíncrono e o MN art. 40, § 2º, descreve processamento imediato na situação cabível. A fila local concretiza o efeito no commit do worker. O recibo não promete prazo de efeito.

Cada submissão aceita gera um novo comando, inclusive com conteúdo igual. `Idempotency-Key` não tem semântica RDE e `codigoAutorizacao` não deduplica. Perda do recibo ou timeout deixa o recebimento possivelmente desconhecido, e a reconciliação por leitura do efeito pode ser inconclusiva. O [adapter do Banco DUP](adapter-rde-banco-dup.md) sinaliza resultado indeterminado e executa uma única tentativa por chamada de comando. A propriedade de efeito único se aplica ao mesmo comando durável internamente.

### Lacunas contratuais remanescentes

Os schemas, headers oficiais, códigos HTTP, envelopes, enumeração de tipos de solicitação, correlação exata em `idUnicosolicitacao` e autorização de polling pelo Sacador dependem de evidência adicional. O relato de 36/37 caracteres e o momento oficial de disponibilidade de `idOptIn` também permanecem em aberto. A política civil de fuso e fim inclusivo, o significado dos filtros e os comportamentos de replay descritos aqui são hipóteses do simulador. O [guia de contratação](https://www.b3.com.br/pt_br/produtos-e-servicos/registro/registro-de-duplicatas/contratacao/) e a [página pública de Produção Assistida](https://content.b3.com.br/duplicatas-escriturais-producao-assistida/) contextualizam o fluxo, com contratos detalhados condicionados ao acesso ao pacote.

## Reprodução no ambiente local

1. Suba o PostgreSQL e aplique Flyway conforme o [guia do ambiente local](../infra/local/README.md). Use um banco local de demonstração. Cadastre o Sacador com UUID `20000000-0000-0000-0000-000000000002` e CNPJ `12ABC34501DE35`, habilitado e com início de operação igual ou anterior à data do exercício. Use o exemplo de INSERT e o procedimento de geração de tokens fictícios da [Escrituração Manual](escrituracao-manual.md#provisionamento-exclusivamente-local).
2. Gere um token por participante e use somente seus hashes SHA-256 na configuração abaixo. As variáveis `RDE_HASH_FINANCIADOR` e `RDE_HASH_SACADOR` contêm os hashes. Os tokens opacos ficam com os clientes da demonstração. O Financiador corresponde ao UUID e CNPJ completos provisionados. O Sacador corresponde ao cadastro local.
3. Provisione as identidades em `duplicata-escritural-signataria-api/.env.signataria.local.yml` e a configuração de Opt-in em `duplicata-escritural-signataria-worker/.env.worker.local.yml`. Os dois arquivos são privados e ficam fora do Git. As datas abaixo correspondem ao [Informe de exemplo](#informe). Para rodar em outra data, ajuste os limites dos dois catálogos e as datas do Informe em conjunto. Use vigência civil em aberto na data da jornada. Mantenha a data da anuência igual à do campo `dataAutorizacao` e anterior ou igual à data UTC do recebimento do Informe. O fim civil de 10 de dezembro em São Paulo corresponde ao limite exclusivo de 11 de dezembro às 03:00 UTC.

Configuração da API.

```yaml
signataria:
  autenticacao-local:
    tokens:
      - sha256: "${RDE_HASH_FINANCIADOR}"
        financiador-id: "20000000-0000-0000-0000-000000000001"
        financiador-cnpj: "11222333000181"
      - sha256: "${RDE_HASH_SACADOR}"
        sacador-id: "20000000-0000-0000-0000-000000000002"
```

Configuração do Worker.

```yaml
signataria:
  opt-in:
    anuencias:
      - financiador-id: "20000000-0000-0000-0000-000000000001"
        financiador-cnpj: "11222333000181"
        sacador-id: "20000000-0000-0000-0000-000000000002"
        sacador-cnpj: "12ABC34501DE35"
        codigo-autorizacao: "OPTIN-DEMO-001"
        data-autorizacao: "2026-12-07"
        abrangencia: AGENDA_ATIVA
        inicio-vigencia: "2026-12-08T03:00:00Z"
        fim-vigencia: "2026-12-11T03:00:00Z"
    impedimentos:
      - financiador-id: "20000000-0000-0000-0000-000000000001"
        financiador-cnpj: "11222333000181"
        sacador-cnpj-origem: "12ABC34501DF16"
        situacao: AUSENCIA_COMPROVADA
        referencia: "opt-out-demo-001"
        valido-desde: "2026-12-08T03:00:00Z"
        valido-ate: "2026-12-11T03:00:00Z"
    processamento:
      habilitado: true
      polling: 1s
      duracao-reserva: 60s
      timeout-execucao: 10s
      maximo-tentativas: 3
      espera-segunda-tentativa: 5s
      espera-terceira-tentativa: 30s
```

O fato de impedimento representa a raiz fictícia `12ABC345` e pode ter origem na filial do exemplo. A titularidade do Sacador e o acesso a Opt-ins continuam restritos ao estabelecimento completo. O limite do fato é exclusivo, assim como o fim interno da vigência. Habilite o agendador apenas no ambiente que deve consumir a fila.

Com o banco migrado e as variáveis de conexão disponíveis, inicie API e Worker em terminais separados na raiz do repositório. [Roteiro local](../infra/local/README.md#composição-local-da-signatária)

```powershell
.\gradlew.bat :duplicata-escritural-signataria-api:bootRun "--args=--spring.profiles.active=local --spring.config.additional-location=optional:file:./.env.signataria.local.yml"
.\gradlew.bat :duplicata-escritural-signataria-worker:bootRun "--args=--spring.profiles.active=local --spring.config.additional-location=file:./.env.worker.local.yml"
```

Use o Swagger UI em `http://localhost:8081/swagger-ui.html` ou o OpenAPI em `http://localhost:8081/v3/api-docs`. No **Authorize**, informe o token fictício do papel correspondente à chamada. Em um cliente HTTP, envie `Authorization: Bearer <token-local>` e `Accept: application/json`. Envie `Content-Type: application/json` no Informe e na manifestação. A confirmação usa `{"data":{"aceiteRecusaOptin":"ACEITAR"}}`. O Opt-out usa corpo vazio, sem query.

| Papel | Chamada | Efeito a observar |
|---|---|---|
| Financiador | `POST /opt/v2/opt-in/sacador` com o Informe de exemplo | `202`, recibo e `Location` |
| Financiador | `GET <Location do Informe>` | Ao chegar a `"4"`, guarde `data[0].idUnicosolicitacao` como `idOptIn` |
| Sacador | `GET /opt/v1/opt-in/consulta/12ABC34501DE35?codigoAutorizacao=OPTIN-DEMO-001` e `GET /opt/v1/opt-in/sacador/{idOptIn}` | Mesmo identificador nas duas respostas e `PENDENTE_APROVACAO` |
| Sacador | `PATCH /sacador/v1/sacador/opt-in/{idOptIn}/aceite` e `GET <Location da confirmação>` | `202` no comando e `"4"` no acompanhamento com o mesmo Opt-in |
| Financiador | `GET /opt/v1/opt-in/consulta/11222333000181?cnpjSacador=12ABC34501DE35` | `APROVADO_SACADOR` no item correspondente ao identificador |
| Sacador | `PATCH /sacador/v1/sacador/opt-in/{idOptIn}/opt-out` e `GET <Location do Opt-out>` | `202` seguido de `"4"` quando a evidência favorável é aplicável |
| Sacador | `GET /opt/v1/opt-in/sacador/{idOptIn}` | `CANCELADO_SACADOR` |

Resolva cada `Location` em relação à URL da Signatária e acompanhe com a credencial de quem recebeu o recibo. Faça polling com intervalo de cerca de 1 segundo e prazo definido pelo cliente. A primeira consulta já pode ser terminal. `"1"` indica trabalho pendente ou reservado. `"2"` encerra o acompanhamento com o motivo público. Se vencer o prazo local, guarde o `Location` para continuar acompanhando. O prazo do cliente e o recibo `202` não determinam o instante do efeito. As respostas HTTP de sucesso usam `application/json`. Erros HTTP RDE usam `application/problem+json`. Ambos incluem `Cache-Control: no-store`.

### Diagnóstico do processamento

- Se o estado permanecer em `"1"`, confirme o perfil `local`, a habilitação do agendador, o acesso ao PostgreSQL e os tempos de polling, espera de retentativa e reserva. Uma reserva abandonada pode aguardar a expiração para ser recuperada.
- Para `ANUENCIA_NAO_VALIDADA`, confira a correspondência das duas identidades completas, do código, da data e da vigência no catálogo independente. Para `CANCELAMENTO_NAO_PERMITIDO`, confira nos registros operacionais se o motivo foi a evidência de impedimento e verifique a raiz, o beneficiário, a situação e o período de validade no catálogo.
- Os eventos `RECEBIMENTO`, `RESERVA`, `EXECUCAO` e `CONCLUSAO` registram o ciclo normal. `RECUPERACAO`, `RETENTATIVA`, `CONFLITO_CONCORRENTE`, `REJEICAO` e `FALHA_DEFINITIVA` distinguem os demais resultados. Os campos estruturados incluem tipo de comando, UUID interno, tentativa e diagnóstico quando aplicável. Para correlacionar um recibo público com um UUID interno, use acesso operacional autorizado ao PostgreSQL local. Preserve os documentos e as credenciais dos participantes fora dos logs.

## Autorização da Agenda e concorrência com Opt-out

A Agenda Online usa a concessão RDE original. Na admissão, resolve a referência pública do Opt-in. A materialização e as leituras protegidas, inclusive por página, usam o vínculo original, conferem UUID e CNPJ completo das partes e exigem aprovação efetivada, abrangência compatível e vigência ativa. O início da vigência e a efetivação da aprovação são inclusivos. O fim da vigência e a efetivação do cancelamento já bloqueiam o acesso. `APROVADO_SACADOR` é uma projeção de transporte que pode aparecer com vigência futura. A autorização legada segue o seu próprio contrato. [Autorização e consulta legadas](autorizacao-consulta.md)

A Signatária revalida `OptIn.autoriza()` na transação da leitura ou materialização, sob `FOR SHARE` obtido por `PESSIMISTIC_READ` na linha do Opt-in. O worker de Opt-out adquire `FOR UPDATE` via JDBC na mesma linha antes de decidir a efetivação. Esse lock conserva a exclusão contra `FOR KEY SHARE`, que seria compatível com o `FOR NO KEY UPDATE` gerado por `PESSIMISTIC_WRITE`. Se a revogação confirmar primeiro, o acesso posterior observa a concessão revogada. Se a operação da Agenda obtiver primeiro o lock compartilhado, o Opt-out aguarda a conclusão da transação. A entrega HTTP de uma leitura já admitida pode ocorrer depois da efetivação do Opt-out. Novos acessos revalidam a concessão. Uma nova concessão permite nova solicitação. A fotografia anterior permanece inacessível quando a concessão original foi revogada. [Autorização e concorrência na Agenda](agenda-online.md#autorização-e-concorrência)

## Rastreabilidade da validação

| Garantia | Componente responsável | Evidência existente | Cobertura e limite |
|---|---|---|---|
| Identidade autenticada por papel, UUID e estabelecimento | Segurança local, `IdentidadeOptIn` e serviços | `OptInRdeHttpTests.segurancaDistingueCredencialInvalidaPapelEDocumentoRde` | HTTP com credenciais fictícias. |
| Anuência independente, ausente ou divergente | `FonteAnuenciaOptIn`, `OptIn` e worker | `ProcessamentoInformeOptInTests.rejeitaSemRetryOuEfeitoQuandoAnuenciaOuRegraDeNegocioFalha`, `OptInTests.rejeitaAnuenciaQueNaoCobreIntegralmenteOInforme` | PostgreSQL e domínio. Catálogo local provisionado. |
| Confirmação expressa, descoberta e acompanhamento automáticos | Controllers RDE, serviços e `AgendadorProcessamentoOptIn` | `OptInRdeAgendadorHttpTests.percorreCicloPorHttpComProcessamentoAutomatico` | HTTP real e PostgreSQL. O polling pode observar conclusão na primeira leitura. |
| Recusa e Opt-out pelos dois papéis | `OptIn` e worker | `OptInRdeHttpTests.recusaConcluiEConfirmacaoPosteriorEhRejeitadaPeloWorker`, `OptInRdeHttpTests.bloqueioNaRaizImpedeSacadorMasBeneficiarioPodeCancelar`, cenário automático do Sacador | HTTP. Os caminhos alternativos usam acionamento controlado do worker. |
| Impedimento por raiz, evidência inaplicável e auditoria | `FonteImpedimentoOptOut`, `ImpedimentoOptOut` e repositório de processamento | `ConfiguracaoInformeOptInTests.fontePorRaizConsideraFatoDeOutraFilialSomenteNoIntervaloProvisionado`, `ProcessamentoInformeOptInTests.optOutSacadorRejeitaEvidenciaAusenteInaplicavelOuDesfavoravel`, cenário automático | Catálogo e PostgreSQL. Cancelamentos anteriores à V6 têm auditoria limitada. |
| Acesso pela identidade de estabelecimento e vigência efetiva | `OptIn.autoriza()` e persistência do agregado | `OptInTests.exigeBeneficiarioSacadorCompletoEAbrangenciaAutorizadaNaConsulta`, `PersistenciaOptInTests.preservaAprovacaoEAutorizacaoNasFronteirasTemporais`, `preservaFronteiraInicialDaVigenciaQuandoAprovacaoOcorreAntes` e `preservaCancelamentoEfetivadoESuasFronteiras` na mesma suíte | Unidade e PostgreSQL. A Agenda aplica a regra à concessão original. |
| Concorrência da Agenda com Opt-out e acesso pela concessão original | `ServicoAutorizacaoAgenda`, `RepositorioOptIn` e processamento de Agenda | `AgendaHttpTests.optOutAguardaLeituraProtegidaEImpedeOProximoAcesso`, `paginaAposFiltrarConcessoesOriginaisEOutraConcessaoNaoRestauraARevogada` na mesma suíte e `ProcessamentoAgendaTests.agendaComLockPrimeiroConfirmaAntesDoCancelamento` e `agendaAguardaOptOutERespeitaResultadoEValidadeDaReserva` | HTTP e PostgreSQL. Os cenários exercitam leitura e materialização sob disputa. |
| Compatibilidade dos locks e registros históricos | Repositório de Opt-in | `PersistenciaOptInTests.locksCompartilhadosDaAgendaCoexistemEImpedemEscrita`, `pessimisticWritePermiteKeyShareQueOForUpdateDoOptOutImpede` na mesma suíte e `ReinicioAutorizacaoTests` | PostgreSQL real. O reinício reconstitui um cancelamento gravado na V4. |
| Prazo da manifestação, vigência encerrada e projeção civil | `OptIn`, worker e mapeamento HTTP | `ProcessamentoInformeOptInTests.manifestacaoForaDaJanelaOuEfeitoForaDaVigenciaSaoRejeitados`, `OptInRdeHttpTests.vigenciaFuturaEManifestacaoTempestivaEfetivadaAposJanela` | PostgreSQL e HTTP. A projeção civil perde a granularidade de registros históricos com horário. |
| Disputa pela reserva e releitura após conflito | `RepositorioProcessamentoOptIn`, versão de `OptIn` e worker | `ProcessamentoInformeOptInTests.duasInstanciasDisputandoComandoObtemUmaSoReserva` e `concorrenciaReverteVersaoObsoletaEReavaliaComAgregadoAtual` na mesma suíte | PostgreSQL com transações concorrentes. |
| Atomicidade do efeito, auditoria e conclusão | Worker e repositórios | `ProcessamentoInformeOptInTests.expirarReservaAposAtualizarOptInReverteOsOutrosComandos` e `falhaTecnicaDepoisDaGravacaoDaAuditoriaReverteCancelamentoEResultado` na mesma suíte | PostgreSQL com falhas induzidas. O cenário automático observa o caminho bem-sucedido. |
| Recuperação, retentativa, falha terminal e executor obsoleto | Worker, política e fila durável | `ProcessamentoInformeOptInTests.reinicioDaAplicacaoRecuperaReservaDuravelAbandonada`, `reservaExpiraDentroDaExecucaoEReverteEfeitosAntesDeRecuperar` e `falhaTransitoriaPersistenteEsgotaTentativasSemEfeitoParcial` na mesma suíte | Reinício de contextos e PostgreSQL real. A suíte aciona o worker de modo controlado após reinício. |
| Efeito único do mesmo comando e referências públicas estáveis | Fila, `ReciboOptIn` e referências V7 | Teste de reinício, cenário automático e `OptInRdeHttpTests.reenvioIgualGeraOutroProtocoloEAceitaEfeitoSeparado` | PostgreSQL e HTTP. Submissões separadas continuam independentes. |
| Isolamento HTTP e paginação consistente | `ServicoConsultaOptIn` e consultas dos repositórios | `OptInRdeHttpTests.filtraEstabelecimentoAntesDaPaginacaoEIsolaRecibos` e `paginaEContagemCompartilhamSnapshotSobEscritaConcorrente` na mesma suíte | HTTP e PostgreSQL. Cada página tem seu próprio snapshot. |
| Formatos, segurança e OpenAPI das sete rotas | Controllers, DTOs, `PadroesRde`, `ErrosRde` e configuração OpenAPI | `OptInRdeHttpTests.negociaRepresentacaoNosTresGets`, `OpenApiHttpTests.preservaSeteOperacoesLegadasEDocumentaRotasRdeComBearerLocal` | Contrato local observado. Lacunas de schema oficial descritas acima. |
| Migrations e dados preexistentes | Flyway V4 a V7 | `MigracaoComandosOptInTests.aplicaV6SobreV5PreservandoLinhasEChecksums` com evolução subsequente à V7 | PostgreSQL com históricos, checksums e referências preservadas. |
| Diagnóstico operacional e erros seguros | Worker e mapeamento RDE | Logs do cenário automático e de `ProcessamentoInformeOptInTests`, `OptInRdeHttpTests.rejeicaoDeAnuenciaEFalhaTecnicaSaoDistintas` | Eventos de sucesso e de falha observados nos logs. Resultados adversos verificados por HTTP. |
