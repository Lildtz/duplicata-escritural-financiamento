# ADR 0007 — Evolução da topologia operacional API e Worker

**Status:** Aceito — separação operacional planejada

**Data:** 2026-12-09

**Escopo:** Executáveis e papéis operacionais do Banco DUP e da Signatária

## 1. Contexto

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
