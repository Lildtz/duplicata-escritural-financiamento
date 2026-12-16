# ADR 0007 — Evolução da topologia operacional API e Worker

**Status:** Aceito — decisão complementar aprovada. Biblioteca interna extraída e executáveis separados na candidata. Aceite operacional planejado.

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
2. **Dois executáveis — implementado na candidata.** A API atende HTTP de negócio e o Worker contém os agendadores e o runtime Kafka. Cada um tem entrypoint, classpath, pool e configuração próprios. A API oferece o comando pontual `migrar`, com credencial de DDL fornecida nessa execução. Nos processos contínuos, Flyway valida o histórico e Hibernate valida o schema. Readiness exige acesso ao primário gravável, enquanto liveness observa o processo. O Worker usa loopback e expõe saúde e métricas protegidas. No desligamento, o relay interrompe novas reservas, o listener encerra após o registro corrente e os agendadores aguardam o trabalho em curso dentro dos prazos configurados. A publicação acrescenta o bootJAR e a imagem do Worker, preservando as guardas por aplicação. [Roteiro local](../../infra/local/README.md#composição-local-da-signatária) · [ADR 0011](0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)
3. **Corte e rollback — planejado.** Aceitar os dois digests OCI da mesma revisão e tentativa de CI como par, no schema V11, e comprovar recuperação, fencing e revogação entre processos. No rollback, drenar ambos e retomar pelo artefato combinado compatível, preservando schema, dados, reservas e offsets. Coexistência de revisões exige verificação própria. [ADR 0010](0010-autoridade-temporal-distribuida-da-signataria.md)
