# Opt-in RDE para Agenda Online

A Signatária simula o Opt-in para um Agente Financiador específico e um Sacador pessoa jurídica local. O subconjunto cobre CNPJ completo, Agenda ativa, sem recorrência, sem seleção de Sacados, vigência explícita e confirmação expressa. As entregas 5.4.3.1 e 5.4.3.2 estabelecem o domínio de Registro, sua persistência e a identidade local dos participantes. A 5.4.3.3 acrescenta o processamento assíncrono durável do Informe pelo Financiador. O contrato local de `consultarecebiveis` mantém seus consumidores e suas autorizações têm ciclo de vida próprio.

## Referências e nível de evidência

| Referência oficial | Versão, data e trechos usados |
|---|---|
| Manual de Operações de Duplicata Escritural da B3 (MO) | V5.1, 03/08/2026. §§ 8.1.1–8.1.6, pp. 51–55, § 8.2.1, pp. 59–61, e § 8.3.4, pp. 82–83. [Manual de Operações](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=50) |
| Manual de Normas de Duplicata Escritural da B3 (MN) | Vigente desde 30/06/2026 na edição consultada. Arts. 39–40, pp. 27–28, art. 50, p. 36, e art. 54, p. 38. [Manual de Normas](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf#page=27) |
| Catálogo de APIs da B3 | Famílias RDE Opt-In, Gerenciamento de Opt-in pelo Sacador, Consulta de Processamentos e Agenda, listadas como `1.0.0-rc1`. A consulta foi ao catálogo público. Os schemas exigiam acesso ao pacote e ficaram sem verificação. [Catálogo de APIs](https://developers.b3.com.br/apis?tag=DUPLICATA+ESCRITURAL) |
| Resolução BCB nº 339 | 24/08/2023, texto consolidado consultado com atualização de 29/12/2025. Arts. 26, III, e 30, § 1º, III. [Resolução BCB nº 339](https://www.bcb.gov.br/estabilidadefinanceira/exibenormativo?numero=339&tipo=Resolu%C3%A7%C3%A3o+BCB) |
| Convenção de Duplicatas Escriturais | Edição de 29/11/2024. §§ 5.9 e 6.3–6.6, a partir da p. 158 do PDF. [Convenção](https://www.bcb.gov.br/content/estabilidadefinanceira/spb_docs/convencoes/Conven%C3%A7%C3%A3o%20entre%20Entidades%20Registradoras%2C%20Deposit%C3%A1rios%20Centrais%20e%20Escrituradores%20-%20Duplicatas%20Escriturais.pdf#page=158) |

As tabelas abaixo registram os nomes e valores documentados no MO. A publicação HTTP depende da revisão do contrato de transporte e das lacunas indicadas ao final.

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
| Partes | O informe traz `dadosInteressado` e `dadosSacador`. O subconjunto usa CNPJ completo e `indicadorCnpjBase=N`. O adaptador futuro deve vincular a identidade autenticada ao documento de negócio. § 8.1.1. |
| Anuência | `codigoAutorizacao` (String de comprimento 40 na tabela), `dataAutorizacao` (data) e `parametrosOptIn`. O código identifica a autorização informada. § 8.1.1. |
| Escopo e vigência | A requisição descreve `abrangenciaAgenda=ATIVA` e `frequenciaAgenda=SEM_RECORRENCIA` para o subconjunto. `vigenciaOptin` com `dataInicioVigencia` e `dataFimVigencia` consta como opcional no MO e é explícita no subconjunto local. `dadosSacadosAbrangidos` é opcional. As respostas listam `ATIVAS`, `ENCERRADAS` e `TODAS` e grafam as datas como `dataInicialVigencia` e `dataFinalVigencia`. §§ 8.1.1–8.1.3. |
| Opt-in | `idOptIn` é a referência externa na consulta individual e nos comandos. As consultas descrevem `statusOptIn` com `PENDENTE_APROVACAO`, `PRE-CONFIRMADO`, `APROVADO_SACADOR`, `RECUSADO_SACADOR`, `CANCELADO_SACADOR`, `CANCELADO_FINANCIADOR` e `VENCIDO`. §§ 8.1.2–8.1.6. |
| Manifestação | `aceiteRecusaOptin` aceita `ACEITAR` ou `RECUSAR`. A tabela lista `NAO_AUTORIZADO` e `PARAMETROS_INCORRETOS` para `motivoRecusaOptin`. § 8.1.4. |
| Processamento | Os recibos de Opt-out descrevem `idProcessamento`, `dataHoraProcessamento` e `meta.requestDateTime`. A consulta genérica lista, como exemplos de filtro, `EM_PROCESSAMENTO` (1), `NAO_PROCESSADO` (2), `PROCESSADO_PARCIAL` (3) e `PROCESSADO_COMPLETO` (4). A consulta prevê `idUnicosolicitacao` em caso de sucesso. §§ 8.1.5–8.1.6, 8.3.4. |

## Fluxo e políticas internas

1. O Financiador autenticado informa uma anuência específica. O agregado nasce pendente após receber evidência simulada e independente que vincula código, data, partes e parâmetros. O código de autorização identifica a anuência. A futura deduplicação do transporte terá contrato próprio.
2. O Sacador correspondente aceita ou recusa. O domínio recebe o instante do informe, o limite da manifestação, os instantes da manifestação e da efetivação e os limites da vigência. A manifestação vale no intervalo `[informe, limite)`. O efeito ocorre a partir da manifestação e antes do fim da vigência, inclusive quando a manifestação foi tempestiva e o efeito acontece após seu limite. A data da anuência deve ser anterior ou igual à data UTC do informe. Esses limites são políticas internas até a confirmação do contrato.
3. O domínio usa `PENDENTE`, `APROVADO`, `RECUSADO` e `CANCELADO`. Ele distingue aprovação efetivada, processamento e acesso à Agenda. A autorização exige aprovação já efetivada, vigência `[início, fim)`, beneficiário exato, Sacador com UUID e CNPJ completo correspondentes, abrangência compatível e ausência de cancelamento efetivado. O vencimento é avaliado no instante recebido. O UUID interno e a identidade externa opaca são campos separados.
4. O cancelamento efetivado encerra o acesso naquele instante. Para o Sacador, a evidência de ausência de impedimento deve corresponder ao Financiador, à raiz do CNPJ do Sacador e, por política interna, ao instante exato da efetivação. Um impedimento comprovado abrange as filiais da raiz correspondente. Informação ausente ou indeterminada impede o cancelamento pelo Sacador. O Financiador beneficiário pode cancelar pela própria operação. A retomada de acesso exige novo Opt-in. [Manual de Normas, arts. 39–40, 50 e 54](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf#page=27)

O subconjunto adia pré-confirmação, recorrência, Agenda histórica, acesso por CNPJ base ou por Sacados selecionados, Opt-in de Titular, intermediação, ciclo de contratos e materialização de Agenda. Confirmação, recusa e Opt-out existem como efeitos de domínio. Seus comandos e o transporte RDE continuam em incrementos próprios.

## Persistência e identidade local

- A migration `V4__opt_in_rde.sql` cria `escrituradora.opt_in_rde`. A linha conserva os dados imutáveis do informe e os campos da anuência efetivamente recebida em grupos distintos. Ela registra o resultado, o motivo e os instantes da manifestação, além do autor e do instante do cancelamento. Estado e vigência efetiva são calculados no domínio. A referência externa é opaca e única quando preenchida. O código de autorização pode se repetir. A migration cria apenas a tabela nova, sem copiar autorizações ou exigir vínculo histórico com o cadastro do Sacador.
- O repositório usa `JdbcClient` no PostgreSQL da Signatária. A leitura valida as identidades, a correspondência da anuência, a estrutura e a cronologia dos fatos recuperados. A reconstituição carrega um cancelamento já efetivado diretamente. Para auditoria desse ato, a linha guarda o autor e o instante. O registro da evidência de impedimento usada na decisão e de sua origem fica para a integração da fonte. A futura aplicação deve obter a anuência fora do informe e vincular a evidência de impedimento ao instante de efetivação de seu relógio confiável.
- Cada leitura conserva sua versão original. A gravação dos efeitos usa um único `UPDATE` condicionado ao UUID e a essa versão. Uma atualização obsoleta falha e requer nova leitura e reavaliação do comando. A transação Spring pode agrupar esse efeito com futuras escritas locais. O incremento atual oferece inclusão, leitura por UUID ou referência externa e gravação de efeitos.
- O filtro local resolve o Sacador pelo UUID do token no cadastro existente e entrega o CNPJ completo da fotografia. Para o Financiador, configure `financiador-cnpj` junto a `financiador-id` e `sha256` no item de `signataria.autenticacao-local.tokens`. O provisionamento valida e canoniza CNPJ numérico ou alfanumérico e rejeita vínculos conflitantes de UUID e documento. Um token legado sem CNPJ continua autenticando o Financiador pelo UUID nas operações legadas e fica sem documento apto ao Opt-in RDE, inclusive quando outro token do mesmo UUID tem documento. O futuro fluxo deve obter as identidades desses principais autenticados.
- O repositório usa `TIMESTAMPTZ(6)` e faz a conversão JDBC com offset UTC. Instantes de gravação com fração de microssegundo são rejeitados antes da escrita. O Informe normaliza seus instantes antes da decisão. O futuro comando de Opt-out deverá vincular a evidência de impedimento a um instante representável. A comparação do domínio mantém as fronteiras inclusivas e exclusivas e o corte no instante do cancelamento.

## Processamento interno do Informe

O recebimento aceita um principal autenticado com CNPJ provisionado, resolve o Sacador habilitado pelo CNPJ completo e grava o comando em `escrituradora.processamento_opt_in` (migration V5). Os dados recebidos ficam em colunas tipadas e permanecem imutáveis nas transições. O UUID do processamento é entregue ao chamador interno após o commit. Um segundo UUID, distinto e reservado para o efeito, permanece estável em todas as tentativas. O código de autorização serve à busca da anuência. Uma nova solicitação recebe dois novos UUIDs mesmo quando usa o mesmo código.

| Estado interno | Comportamento |
|---|---|
| `PENDENTE` | Comando aguardando reserva no instante elegível, inclusive depois de uma falha recuperável. |
| `EM_EXECUCAO` | Reserva exclusiva com número da tentativa e instante de expiração. |
| `CONCLUIDO` | Opt-in **pendente** criado na mesma transação. O resultado guarda o UUID do efeito, com chave estrangeira para o Opt-in e verificação de que corresponde ao UUID previsto. |
| `REJEITADO` | Validação de negócio rejeitada com diagnóstico interno. Estado terminal. |
| `FALHA_DEFINITIVA` | Falha técnica sem retentativa ou orçamento de tentativas esgotado. Estado terminal. |

O worker seleciona até uma linha por ciclo com `FOR UPDATE SKIP LOCKED`, na ordem do instante elegível, recebimento e UUID. Uma reserva vencida é recuperada na fronteira exata da expiração. A recuperação agenda a próxima tentativa ou encerra a falha se o orçamento acabou. A tentativa numerada protege a titularidade. Durante a execução, o worker bloqueia a linha, verifica a titularidade antes de qualquer efeito e confere novamente os limites antes de inserir e concluir. O bloqueio permanece até o commit e a conclusão também verifica a tentativa no SQL. Assim, uma tentativa obsoleta fica sem acesso de escrita tanto ao efeito quanto ao resultado.

A revalidação do Sacador, a consulta à fonte local, a criação do Opt-in e a conclusão usam a transação de execução. Se a escrita falhar, o diagnóstico é gravado em transação posterior ao rollback e só enquanto a tentativa ainda detiver a reserva. Caso essa gravação também falhe ou o processo encerre antes dela, outro ciclo recupera a reserva vencida. As garantias cobrem um efeito por comando durável no PostgreSQL local. Políticas de repetição HTTP e identificadores externos seguem pendentes.

A fonte simulada é exclusiva do perfil `local`. Provisione `signataria.opt-in.anuencias[n]` com `financiador-id`, `financiador-cnpj`, `sacador-id`, `sacador-cnpj`, `codigo-autorizacao`, `data-autorizacao`, `abrangencia=AGENDA_ATIVA`, `inicio-vigencia` e `fim-vigencia`. O catálogo é imutável após a inicialização de cada instância. A busca usa as identidades completas e o código, e a execução confere data e parâmetros contra a evidência retornada. Catálogo vazio é válido e leva à rejeição por anuência ausente. Entradas duplicadas para a mesma chave impedem a inicialização. Instâncias que disputam a mesma fila local devem usar o mesmo catálogo, a mesma política de processamento e relógios alinhados.

O relógio da aplicação fornece os instantes operacionais truncados para microssegundos, a mesma precisão aplicada à vigência recebida e à evidência provisionada. O limite interno de 24 horas parte do recebimento original e permanece fixo durante retentativas. Se a execução atingir o fim da vigência ou o limite da janela antes da conclusão da gravação, o comando é rejeitado. A confirmação futura mantém a janela `[recebimento, limite)` e a autorização conserva a vigência `[início, fim)`. Essas escolhas são políticas do simulador.

No perfil `local`, habilite o agendador com `signataria.opt-in.processamento.habilitado=true`. O worker nasce desabilitado. O polling padrão é de `1s`, com reserva de `60s`, timeout transacional de `10s` e até três tentativas. Os atrasos padrão são de `5s` e `30s` (`espera-segunda-tentativa` e `espera-terceira-tentativa`). Falhas transitórias de infraestrutura e disputas concorrentes são elegíveis a retentativa. Rejeições de negócio e falhas definitivas encerram o comando. Os logs correlacionam recebimento, reserva, execução, recuperação e desfecho pelo UUID interno e número de tentativa. Os diagnósticos e estados deste fluxo são internos ao simulador.

## Lacunas para a revisão HTTP

| Lacuna no material consultado | Decisão futura |
|---|---|
| Os recibos do informe e do aceite não estão detalhados. Códigos HTTP, headers, erros e repetição de comandos exigem confirmação. | Verificar os schemas e a documentação do transporte antes de publicar DTOs ou testes de contrato. |
| As tabelas de consulta vinculam `idOptIn` à geração de Agenda, enquanto outros comandos o requerem. O comprimento indicado para o campo difere entre Opt-in e Agenda. | Confirmar momento de atribuição, formato e correlação com o processamento. Manter a identidade externa opaca no domínio. |
| As requisições e respostas descrevem valores diferentes para abrangência. As tabelas do manual não bastam para confirmar todos os formatos, enums e campos obrigatórios. | Mapear por operação após validação, preservando as diferenças verificadas. |
| O acompanhamento genérico não demonstra como correlacionar todos os comandos nem a visibilidade do progresso para o Sacador. | Confirmar identificador, perfis, filtros, estados observáveis e efeito das rejeições posteriores. |
| O MO traz a janela de 24 horas, com lacunas sobre fronteiras, fuso e efeito posterior. O MN, art. 40, § 2º, descreve processamento imediato do Opt-out pelo Sacador sem contrato vigente, e o MO descreve a chamada assíncrona. | Confirmar a relação entre recibo e efeito. O art. 40, § 3º, trata de consultas futuras. O acesso a uma Agenda já materializada exige revisão contratual e revalidação da autorização conforme a política do projeto. |
