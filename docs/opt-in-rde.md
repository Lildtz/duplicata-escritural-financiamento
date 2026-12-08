# Opt-in RDE para Agenda Online

A Signatária simula o Opt-in para um Agente Financiador específico e um Sacador pessoa jurídica local. O subconjunto cobre CNPJ completo, Agenda ativa, sem recorrência, sem seleção de Sacados, vigência explícita e confirmação expressa. As entregas 5.4.3.1 e 5.4.3.2 estabelecem o domínio de Registro, sua persistência e a identidade local dos participantes. A 5.4.3.3 acrescenta o Informe assíncrono durável pelo Financiador. A 5.4.3.4 usa a mesma fila para confirmação e recusa pelo Sacador e Opt-out pelo Sacador ou pelo Financiador beneficiário. O contrato local de `consultarecebiveis` mantém seus consumidores e suas autorizações têm ciclo de vida próprio.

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

O subconjunto adia pré-confirmação, recorrência, Agenda histórica, acesso por CNPJ base ou por Sacados selecionados, Opt-in de Titular, intermediação, ciclo de contratos e materialização de Agenda. Os comandos RDE desta etapa têm entrada interna no perfil `local`. O transporte depende das lacunas registradas ao final.

## Persistência e identidade local

- A migration `V4__opt_in_rde.sql` cria `escrituradora.opt_in_rde`. A linha conserva os dados imutáveis do informe e os campos da anuência efetivamente recebida em grupos distintos. Ela registra o resultado, o motivo e os instantes da manifestação, além do autor e do instante do cancelamento. Estado e vigência efetiva são calculados no domínio. A referência externa é opaca e única quando preenchida. O código de autorização pode se repetir. A migration cria apenas a tabela nova, sem copiar autorizações ou exigir vínculo histórico com o cadastro do Sacador.
- O repositório usa `JdbcClient` no PostgreSQL da Signatária. A leitura valida as identidades, a correspondência da anuência, a estrutura e a cronologia dos fatos recuperados. A reconstituição carrega um cancelamento já efetivado diretamente. Para auditoria desse ato, a linha guarda o autor e o instante. Cancelamentos persistidos antes da V6 continuam legíveis e preservam autor e instante. A origem e a situação da evidência usada nesses atos históricos não foram registradas.
- Cada leitura conserva sua versão original. A gravação dos efeitos usa um único `UPDATE` condicionado ao UUID e a essa versão. Uma atualização obsoleta falha e requer nova leitura e reavaliação do comando. A transação de execução agrupa o efeito e a conclusão do processamento.
- O filtro local resolve o Sacador pelo UUID do token no cadastro existente e entrega o CNPJ completo da fotografia. Para o Financiador, configure `financiador-cnpj` junto a `financiador-id` e `sha256` no item de `signataria.autenticacao-local.tokens`. O provisionamento valida e canoniza CNPJ numérico ou alfanumérico e rejeita vínculos conflitantes de UUID e documento. Um token legado sem CNPJ continua autenticando o Financiador pelo UUID nas operações legadas e fica sem documento apto ao Opt-in RDE, inclusive quando outro token do mesmo UUID tem documento. O recebimento interno usa esses principais autenticados e reconfirma o cadastro habilitado do Sacador pelo UUID e CNPJ completo.
- O repositório usa `TIMESTAMPTZ(6)` e faz a conversão JDBC com offset UTC. Instantes de gravação com fração de microssegundo são rejeitados antes da escrita. O worker normaliza seus instantes antes da decisão. O Opt-out pelo Sacador vincula a evidência ao mesmo instante usado no efeito. A comparação do domínio mantém as fronteiras inclusivas e exclusivas e o corte no instante do cancelamento.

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

### Fontes locais e auditoria

Provisione `signataria.opt-in.anuencias[n]` com `financiador-id`, `financiador-cnpj`, `sacador-id`, `sacador-cnpj`, `codigo-autorizacao`, `data-autorizacao`, `abrangencia=AGENDA_ATIVA`, `inicio-vigencia` e `fim-vigencia`. A busca usa as identidades completas e o código. A execução confere data e parâmetros. Catálogo vazio leva à rejeição por anuência ausente.

Provisione `signataria.opt-in.impedimentos[n]` com `financiador-id`, `financiador-cnpj`, `sacador-cnpj-origem`, `situacao`, `referencia`, `valido-desde` e `valido-ate`. Use referências fictícias identificáveis e limites UTC representáveis em microssegundos. Cada item representa a situação apurada para uma raiz inteira no intervalo `[valido-desde, valido-ate)`. O CNPJ de origem é completo e pode pertencer a outra filial da mesma raiz. A verificação de acesso à Agenda continua usando o CNPJ completo do Sacador autorizado.

O catálogo admite `AUSENCIA_COMPROVADA`, `IMPEDIMENTO_COMPROVADO` ou `INDETERMINADA`. O worker pede uma avaliação para o instante confiável da tentativa. O catálogo emite evidência somente quando o fato provisionado cobre esse instante. Catálogo vazio, chave ausente ou fato fora do intervalo produzem ausência de evidência. Evidência ausente, incompatível, indeterminada ou impeditiva produz rejeição com diagnóstico interno. Os dois catálogos são imutáveis após a inicialização e rejeitam chaves duplicadas. Para impedimentos, a chave é Financiador e raiz do Sacador. Instâncias que compartilham a fila devem usar catálogos e políticas iguais e relógios alinhados. A fonte simula fatos provisionados e tem alcance restrito a eles.

A evidência favorável é registrada na linha do processamento concluído. O registro guarda situação, instante de avaliação e referência com prefixo `catalogo-local:`. O mesmo registro vincula o processamento, o alvo e as partes conferidas. A raiz resulta do CNPJ canônico do Sacador guardado nessa linha. O worker verifica igualdade com o Financiador, a raiz e o instante retornados antes de gravar. O cancelamento, a auditoria e a conclusão confirmam juntos na mesma transação PostgreSQL. Uma falha reverte os três. Rejeições conservam o diagnóstico da decisão. Para cancelamentos anteriores à V6, a auditoria histórica se limita a autor e instante.

### Relógio e operação

O relógio da aplicação fornece os instantes operacionais truncados para microssegundos. O recebimento original do Informe fixa o início da janela de manifestação de 24 horas. O Informe exige que tanto a janela quanto a vigência permaneçam abertas nas verificações de execução e conclusão. Ao receber confirmação ou recusa, o serviço fixa a manifestação do Sacador no instante daquele recebimento. O worker usa a mesma manifestação em todas as tentativas e registra o efeito no instante da tentativa que o produz. A manifestação é válida em `[informe, limite)`. A confirmação e a recusa tempestivas podem ser efetivadas depois da janela, desde que respeitem o fim exclusivo da vigência e as demais invariantes. O Opt-out corta a autorização no instante efetivado. O resultado e o efeito tornam-se visíveis juntos após o commit. As verificações do relógio ocorrem dentro da transação e não limitam o instante físico do commit.

No perfil `local`, habilite o agendador com `signataria.opt-in.processamento.habilitado=true`. O worker nasce desabilitado. O polling padrão é de `1s`, com reserva de `60s`, timeout transacional de `10s` e até três tentativas. Os atrasos padrão são de `5s` e `30s` (`espera-segunda-tentativa` e `espera-terceira-tentativa`). Logs correlacionam os eventos pelo tipo de comando, UUID interno e número de tentativa. Estados, diagnósticos, identificadores internos e políticas temporais pertencem ao simulador.

## Lacunas para a revisão HTTP

| Lacuna no material consultado | Decisão futura |
|---|---|
| Os recibos do informe e do aceite não estão detalhados. Códigos HTTP, headers, erros e repetição de comandos exigem confirmação. | Verificar os schemas e a documentação do transporte antes de publicar DTOs ou testes de contrato. |
| As tabelas de consulta vinculam `idOptIn` à geração de Agenda, enquanto outros comandos o requerem. O comprimento indicado para o campo difere entre Opt-in e Agenda. | Confirmar momento de atribuição, formato e correlação com o processamento. Manter a identidade externa opaca no domínio. |
| As requisições e respostas descrevem valores diferentes para abrangência. As tabelas do manual não bastam para confirmar todos os formatos, enums e campos obrigatórios. | Mapear por operação após validação, preservando as diferenças verificadas. |
| O acompanhamento genérico não demonstra como correlacionar todos os comandos nem a visibilidade do progresso para o Sacador. | Confirmar identificador, perfis, filtros, estados observáveis e efeito das rejeições posteriores. |
| O MO traz a janela de 24 horas, com lacunas sobre fronteiras, fuso e efeito posterior. O MN, art. 40, § 2º, descreve processamento imediato do Opt-out pelo Sacador sem contrato vigente, e o MO descreve a chamada assíncrona. | Confirmar a relação entre recibo e efeito. O art. 40, § 3º, trata de consultas futuras. O acesso a uma Agenda já materializada exige revisão contratual e revalidação da autorização conforme a política do projeto. |
