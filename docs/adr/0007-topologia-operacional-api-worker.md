# ADR 0007 — Evolução da topologia operacional API e Worker

**Status:** Aceito — integrado à `main` pelo PR #37 e com aceite operacional aprovado. [Encerramento e evidências](#encerramento-e-aceite-operacional)

**Data:** 2026-12-09

**Escopo:** Executáveis e papéis operacionais do Banco DUP e da Signatária

## 1. Contexto

As seções 1 a 6 registram o contexto e a estratégia original. A seção 7
registra a decisão complementar em vigor.

O monorepo produz dois JARs executáveis. A Signatária hospeda capacidades
distintas e agendadores no mesmo processo. A arquitetura preserva as
fronteiras do [ADR 0003](0003-consolidacao-papeis-signataria.md).
A revisão diagnóstica constatou que a inicialização atual da Signatária
sem contexto servlet falha porque a configuração de segurança exige
`HttpSecurity`.

## 2. Problema

Precisamos evoluir para escalar, observar e drenar APIs e workers de
forma independente, preservando a propriedade dos dados e as garantias
transacionais existentes.

## 3. Alternativas consideradas

- **A — Dois executáveis atuais.** Menor impacto em build, deploy e CI.
  API e workers disputam recursos no mesmo runtime.
- **B — Papéis por configuração, no mesmo artefato.** Isola runtime e
  permite dimensionamento por papel. Exige regras explícitas de ativação
  e mantém o acoplamento ao schema.
- **C — JARs e módulos distintos.** Permite dependências e deploy por
  executável. Amplia a matriz de compatibilidade, build e publicação.
- **D — Decomposição por capacidade.** Requer propriedade autônoma de
  dados e fronteiras reais. Separar o banco entre Agenda e Opt-in altera
  diretamente a garantia de revogação.

## 4. Decisão

1. Preservar **A** durante a conclusão da Entrega 5.4.6.
2. Introduzir o piloto Kafka interno na Signatária nos executáveis atuais.
3. Entregar **B** como incremento planejado do portfólio para a Signatária.
   Usar o mesmo artefato com papéis explícitos de API e Worker. Ativar
   controllers, segurança servlet e OpenAPI no papel adequado. Ativar
   consumers, relay e schedulers apenas nos papéis responsáveis. O papel
   Worker do Banco DUP depende de caso durável concreto nessa instituição.
4. Avaliar **C** após validar os papéis em operação. Bibliotecas internas
   só serão extraídas dentro da instituição e para responsabilidades
   concretas. Módulos `core` genéricos e bibliotecas de domínio
   compartilhadas entre instituições ficam fora da estratégia.
5. Avaliar **D** apenas com benefício demonstrado e desenho aprovado de
   dados, contratos e consistência.

## 5. Garantias e consequências

Cada instituição continua proprietária de seus dados. Na Signatária,
haverá responsabilidade única pela execução das migrations, antes da
subida dos papéis. Ambos validam o schema e devem ter compatibilidade
comprovada quando versões coexistirem. Papéis podem ter pools, concorrência,
backpressure, readiness e graceful shutdown próprios. Liveness distingue
travamento do processo de indisponibilidade de suas dependências.
Isolamento de falhas é parcial, pois os papéis compartilham o banco
institucional e disputam recursos comuns.

A agenda e o Opt-out continuam coordenados por locks da mesma base
PostgreSQL. A leitura e a materialização usam o Opt-in original
na transação da operação, com revalidação final. O Opt-out obtém lock
exclusivo. A separação de processos só é aceitável se preservar essa
coordenação e as transações locais. Uma projeção alimentada por eventos
não substitui a autorização.

A separação operacional também depende da validação integral da
autoridade temporal da Signatária, com o corte coordenado definido no
[ADR 0010](0010-autoridade-temporal-distribuida-da-signataria.md).

API e Worker em processos separados são papéis de um mesmo sistema
enquanto compartilham schema e regras de evolução. A extração de JARs
e a decomposição por capacidades exigem aprovação própria após
evidência de ganho em escala, isolamento ou autonomia de implantação.

[Arquitetura e implantação](../arquitetura.md) ·
[Critérios do incremento operacional](../roadmap.md#eventos-e-consistência-distribuída) ·
[ADR 0004](0004-politica-temporal-da-escrituracao.md) ·
[ADR 0005](0005-independencia-institucional-e-mensageria-interna.md) ·
[ADR 0006](0006-publicacao-duravel-e-idempotencia.md)

Registro original do commit local `eb4153dcd5b9b7a3c0f0ff298819f3c8197d4474`, na branch `feat/consultas-carteira-rde`.

## 6. Estratégia inicial aprovada

A Architecture Review aprovou a composição no mesmo bootJAR e na mesma imagem da Signatária. A primeira operação separada usará uma instância de cada papel, o mesmo digest, o PostgreSQL primário com schema `escrituradora` V11 e, quando habilitado, o Kafka interno já existente. O modo combinado segue como padrão local. [ADR 0010](0010-autoridade-temporal-distribuida-da-signataria.md) · [ADR 0011](0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

### Incremento 1 — composição dos papéis

`signataria.papel` aceita `combinado`, `api` e `worker`. Ausência da propriedade seleciona `combinado`. O papel compõe com `local`, `monitoramento` e as flags dos processamentos existentes.

| Capacidade | Combinado | API | Worker |
| --- | --- | --- | --- |
| Controllers e tratamento de erros de negócio | Conforme perfis atuais | Conforme perfis atuais | Desativados |
| Segurança dos participantes e OpenAPI | Conforme perfis atuais | Conforme perfis atuais | Desativados |
| Admissão e registro da Outbox | Registro na transação da admissão com piloto ativo | Mesmo registro, sem cliente Kafka | Sem admissão HTTP |
| Varreduras de Escrituração, Opt-in e Agenda | Pelas flags e perfis atuais | Desativadas | Pelas flags e perfis atuais |
| Producer, consumidor, relay e expurgo da Outbox | Com piloto local ativo e recuperação por varredura | Desativados | Com piloto local ativo e recuperação por varredura |
| Actuator | Exposição atual | Exposição atual | Saúde sem detalhes em loopback, com Prometheus e Basic exclusivos no perfil `monitoramento` |

O Worker usa servidor servlet restrito à superfície operacional existente. O Springdoc é desativado mesmo sob `local`, a cadeia de segurança recusa as demais rotas e a autenticação de métricas permanece isolada. A configuração do piloto exige recuperação PostgreSQL habilitada. A API e o Worker devem usar a mesma habilitação do piloto no ambiente separado.

A admissão depende diretamente da Outbox. Com o piloto local habilitado, o registro é obrigatório para o comando vencedor e usa a transação `READ COMMITTED` da admissão. Uma falha de registro reverte o comando. O relay e o consumidor continuam usando as mesmas reservas, fencing e confirmações duráveis. A autorização e as capturas temporais do PostgreSQL mantêm as fronteiras transacionais existentes.

### Incrementos seguintes

O incremento 2 concentra a execução de Flyway em uma etapa pontual anterior aos papéis, usando o mesmo artefato. API e Worker validarão o histórico Flyway e o schema Hibernate. Também serão definidos os limites por papel, as sondas de readiness e liveness e a drenagem com prazo para HTTP, agendadores, relay e listener.

O incremento 3 comprovará o corte e o rollback coordenados com dois processos e a mesma autoridade temporal. O aceite cobre preservação de comandos, fotografias, autorizações, reservas e offsets, compatibilidade com o artefato de retorno e recuperação sob falha. Coexistência entre versões exige verificação própria. [Corte e rollback da autoridade temporal](../../infra/local/README.md#corte-e-rollback-da-autoridade-temporal)

## 7. Decisão complementar — dois executáveis da Signatária

A Architecture Review aprova `duplicata-escritural-signataria-api` e `duplicata-escritural-signataria-worker` como subprojetos Gradle executáveis, com bootJARs e imagens distintos. A decisão sucede a proposta de um único bootJAR das seções 4 e 6. A composição por papel implementada no incremento 1 serve como referência para ativação, segurança e atomicidade. Os dois executáveis pertencem à Signatária e compartilham seu schema e suas regras de evolução. O Banco DUP mantém a fronteira HTTP e a infraestrutura própria. [ADR 0005](0005-independencia-institucional-e-mensageria-interna.md)

1. **Biblioteca interna — extraída.** `duplicata-escritural-signataria-processamento` usa Java Library e reúne as operações e modelos de Escrituração e Registro, seus repositórios, Outbox JDBC, migrations e fonte temporal PostgreSQL. A instrumentação preserva os sinais e as confirmações após commit. Durante a extração, o executável combinado preservou a configuração original.
2. **Dois executáveis — integrados à `main`.** A API atende HTTP de negócio e o Worker contém os agendadores e o runtime Kafka. Cada um tem entrypoint, classpath, pool e configuração próprios. A API oferece o comando pontual `migrar`, com credencial de DDL fornecida nessa execução. Nos processos contínuos, Flyway valida o histórico e Hibernate valida o schema. Readiness exige acesso ao primário gravável, enquanto liveness observa o processo. O Worker usa loopback e expõe saúde e métricas protegidas. No desligamento, o relay interrompe novas reservas, o listener encerra após o registro corrente e os agendadores aguardam o trabalho em curso dentro dos prazos configurados. A publicação acrescenta o bootJAR e a imagem do Worker, preservando as guardas por aplicação. [Roteiro local](../../infra/local/README.md#composição-local-da-signatária) · [ADR 0011](0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)
3. **Corte e rollback — aceite operacional local aprovado.** O ensaio no schema V11 comprovou corte, recuperação, revogação entre processos e retorno ao artefato combinado compatível, com drenagem antes da troca. A validação reaproveitou a prova de fencing da etapa 2. A promoção remota exige o par de digests OCI da mesma revisão e tentativa de CI autorizada. Coexistência de revisões exige verificação própria. [ADR 0010](0010-autoridade-temporal-distribuida-da-signataria.md)

### Ensaio integrado da etapa 3

Base da candidata: `e112b88f639b8a4cf632a3c72af3d579a9e204f7`. Alvo
combinado de rollback: `2f2a4672acb716e56549f8970e3811ad5b684abd`.
PostgreSQL 18 em volume descartável, schema V11, Kafka 4.1.1 em rede
interna e Prometheus 3.13.5. O ensaio usa o mesmo primário e o mesmo grupo
Kafka em cada troca. [Roteiro de corte](../../infra/local/README.md#corte-e-rollback-da-autoridade-temporal)

- **Acesso ao schema.** A migration pontual aplicou V1–V11 com usuário próprio.
  A API e o Worker usaram credenciais distintas. As sondas de privilégio
  confirmaram a recusa de `CREATE TABLE`, `CREATE TEMP TABLE`, `ALTER TABLE`
  e escrita no histórico Flyway.
- **Corte.** O combinado concluiu uma Escrituração e confirmou a Outbox antes
  do SIGTERM. API e Worker subiram sobre o mesmo V11, preservaram o histórico
  Flyway e devolveram o mesmo processamento em replay idempotente, com uma
  única linha de Outbox.
- **Interrupção e recuperação.** Com Kafka suspenso, a API admitiu uma nova
  Escrituração. A varredura concluiu o comando e o Worker foi morto por
  SIGKILL com a reserva da Outbox persistida. O Worker de reposição recuperou
  a publicação e confirmou o ACK, mantendo uma única tentativa de Escrituração.
- **Rollback.** API e Worker encerraram por SIGTERM dentro da janela de
  30 segundos após a confirmação dos efeitos em curso. O combinado voltou
  com a credencial de runtime e Flyway desabilitado, sobre V11 previamente
  validada. Preservou o histórico e o processamento e completou nova
  Escrituração com Outbox. O offset da partição do grupo Kafka avançou
  de 1 no combinado inicial para 2 após a recuperação e 3 após o retorno.
- **Concorrência Agenda–Opt-out.** O PostgreSQL mostrou o PID do Worker
  bloqueado pelo PID da API durante a leitura da Agenda protegida pelo Opt-in
  original. A leitura em curso retornou 200. Após a efetivação do Opt-out,
  o detalhe retornou 404, a lista ficou vazia e a fotografia continuou
  concluída no histórico.
- **Saúde e métricas.** Prometheus coletou os dois jobs com `up=1`. O Worker
  retornou 401 sem Basic e exportou a métrica de pendências da Outbox com a
  credencial operacional. Com PostgreSQL suspenso, ambos retornaram 503 em
  readiness e 200 em liveness. A readiness voltou após a retomada do banco.
- **Empacotamento.** Três imagens locais passaram nas guardas de integridade,
  origem, metadados e usuário do ADR 0011. O ensaio de origem usa uma identidade
  simulada de CI. [Digests e limites](../continuous-delivery.md#ensaio-local-de-empacotamento-do-adr-0007)

Evidências reaproveitadas da etapa 2: 600 testes da Signatária API, 39 do
Worker, 12 verticais do Banco DUP, 29 dos scripts de publicação e os
cenários PromQL. A guarda de fencing contra confirmação com reserva obsoleta
já foi exercitada no teste focado de relay com Kafka e PostgreSQL reais.

O relógio PostgreSQL continua sem garantia de monotonicidade. O ensaio de
separação não inclui troca de primário, coexistência de revisões diferentes,
publicação ou deployment remoto.

O rollback exercitou Escrituração e Outbox. A concorrência e a preservação
da fotografia após a revogação foram verificadas em cenário próprio.
O desligamento abrupto com reserva ativa foi verificado separadamente.
A prova de token obsoleto foi reaproveitada da etapa 2, juntamente com a
evidência integrada de recuperação da reserva por outro processo.

#### Drenagem ativa do Worker

O ensaio complementar reutilizou as imagens locais de `e112b88`, com
PostgreSQL 18 descartável, schema V11 e piloto Kafka desabilitado.
A API admitiu dois comandos e uma barreira de lock PostgreSQL reteve o
primeiro no INSERT de T2. Ao receber SIGTERM, o Worker iniciou a drenagem
com o comando corrente em `EM_PROCESSAMENTO`, uma tentativa e reserva
ativa. O segundo continuou `PENDENTE`, com zero tentativas e sem reserva.

Após liberar a barreira, a transação corrente confirmou e o Worker saiu
com código 143 em 0,6 s desde o sinal, sem adquirir o segundo comando.
O Worker de reposição concluiu a pendência na primeira tentativa, sem
reenvio HTTP. Os dois comandos terminaram com uma tentativa cada e
exatamente duas duplicatas persistidas.

O resultado cobre a varredura PostgreSQL da Escrituração. A drenagem de
requisições HTTP e de operações em voo no relay, no listener Kafka ou
nas filas de Opt-in e Agenda fica fora deste ensaio complementar.

#### Achados HIGH adicionais do Worker

Na comparação dos relatórios Trivy de 16/12/2026, as três imagens
compartilham as ocorrências de `CVE-2026-136270` em `libc-bin`, `libc6`
e `locales`. Os três achados adicionais do Worker estão em dependências de
compactação trazidas pelo `kafka-clients:4.2.2`.

| Achado | Dependência no bootJAR | Versão corrigida segundo o relatório |
| --- | --- | --- |
| `CVE-2026-106451` | `at.yawk.lz4:lz4-java:1.11.2` | `1.11.4` |
| `CVE-2026-108106` | `org.xerial.snappy:snappy-java:1.1.10.7` | `1.1.10.9` |
| `CVE-2026-93451` | `org.xerial.snappy:snappy-java:1.1.10.7` | `1.1.10.9` |

A classificação e as versões vêm dos relatórios já gerados para
`e112b88`. A guarda do ADR 0011 passou com zero `CRITICAL`.
Os achados `HIGH` seguem registrados para avaliação. [Ensaio de empacotamento](../continuous-delivery.md#ensaio-local-de-empacotamento-do-adr-0007)

### Encerramento e aceite operacional

O PR #37 integrou a separação à `main` no Merge Commit `46af3d8`. O check
**Build e testes** passou na CI de push do merge. A publicação automática
confirmou as três imagens no GHCR. A Signatária API e o Worker formam o
par da mesma revisão e da tentativa 1 da CI `49818672114`. [PR #37](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/37) · [Merge](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/46af3d89876ce2b8eba46e636f195296eb1dd01f) · [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49818672114/job/153494774980) · [Publicação GHCR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49819960120) · [Digests e proveniência por imagem](../continuous-delivery.md#publicação-verificada-do-adr-0007)

O aceite abrange o ensaio integrado local, dentro dos limites registrados
acima, e a cadeia de entrega pós-merge. O deployment remoto permanece
postergado. A pendência dos achados `HIGH` segue no roadmap. [Pendência de segurança](../roadmap.md#eventos-e-consistência-distribuída)
