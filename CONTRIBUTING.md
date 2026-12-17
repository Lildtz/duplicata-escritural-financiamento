# Contribuindo — GitHub Flow

`main` é a referência estável. Cada entrega parte dela em uma feature branch curta,
por exemplo `feat/4.3-github-actions` ou `feat/4.4-monitoramento`. Não utilizamos
branches permanentes `develop`, `release` ou `hotfix`.

## Fluxo por entrega

1. Confira a árvore limpa e a base local/remota antes de criar a branch. Resolva
   divergências de histórico explicitamente; não sincronize ou reescreva histórico
   automaticamente.
2. Implemente somente a entrega, respeitando `AGENTS.md`, ADRs e os contratos.
   Use commits pequenos e coerentes, com Conventional Commits (`feat:`, `fix:`,
   `test:`, `docs:`, `ci:`).
3. Valide conforme o escopo e o risco, seguindo o `AGENTS.md`. Para alterações exclusivamente documentais, revise conteúdo, referências, diagramas afetados e diff. Para o build completo local, com Java 21 e Docker disponíveis:

   ```powershell
   .\gradlew.bat clean build --console=plain
   git diff --check
   git status --short
   ```

   Em Linux, utilize `./gradlew clean build --no-daemon --console=plain`.
4. Publique a feature branch e abra um Pull Request direcionado à `main`, quando
   autorizado. Descreva problema, alteração, validações e limitações reais.
   Na solicitação de revisão, registre o impacto arquitetural, os ADRs, documentos
   e diagramas revisados, as páginas da Wiki afetadas e seu estado, as evidências
   de testes, as limitações conhecidas e as pendências de publicação. Use a
   [Definition of Done](docs/roadmap.md#critérios-de-conclusão) e justifique os itens
   não aplicáveis. A publicação da Wiki exige autorização própria.
   Após abrir o PR, informe o SHA completo da revisão e os links pertinentes.
   Encerre a execução conforme o [AGENTS.md](AGENTS.md#eficiência-operacional-e-consumo-de-tokens).
5. Antes de integrar, confira o Code Review, o aceite técnico e a aprovação da
   CI para a revisão atual do PR.
6. Após aprovação e autorização, realize o merge. Informe o SHA completo do merge
   e os links pertinentes. Encerre a execução. Trate a exclusão da feature branch
   e a atualização da base local em operações separadas, conforme o escopo
   autorizado.

Nunca versione credenciais, PATs, Bearers, arquivos `.env`, dumps ou relatórios gerados.

## CI e relatórios

O workflow [CI](.github/workflows/ci.yml) atende PRs para `main`, pushes em `main`
e execução manual. O job estável chama-se **Build e testes** (`build-test`).
Ele usa Ubuntu 24.04, Temurin 21 e o Wrapper versionado, com validação do JAR e
cache básico pelo `setup-gradle`; `setup-java` não configura outro cache Gradle.
As actions são fixadas por SHA, com a versão correspondente em comentário.
Atualizações devem conferir as releases oficiais e seus commits.

Docker é verificado antes do build. Testcontainers baixa `postgres:18-alpine` e
provisiona bancos descartáveis. A tarefa do Banco DUP gera o JAR da Signatária;
os testes verticais iniciam sua JVM e o receptor OTLP em portas dinâmicas de
loopback, sem PostgreSQL manual, coletor externo ou exclusão de testes.

O build executa `./gradlew clean build --no-daemon --console=plain`, com limite
de 20 minutos para o job. Suítes, testes HTTP, persistência, segurança, OpenAPI,
worker e observabilidade participam do build completo. A quantidade de testes
pode evoluir: não é uma condição fixa de aprovação.
O mesmo job executa os casos PromQL. As entradas e o procedimento de validação
estão no [guia de observabilidade](docs/observabilidade.md#slis-e-metas-experimentais).

Ao final, mesmo após falha, o workflow tenta gerar um resumo numérico dos XMLs
JUnit e publicar o artefato **relatorios-testes**, retido por sete dias:

- `**/build/test-results/test/**/*.xml`
- `**/build/reports/tests/test/**`

Os caminhos cobrem os dois subprojetos. Se a falha ocorrer antes dos testes,
o resumo informa a ausência de XMLs e o upload avisa sobre arquivos ausentes.
O resumo não altera o resultado do build; não há `continue-on-error`. Uma etapa
obrigatória que falha mantém o job com falha. Cancelamento/timeout ou indisponibilidade
do serviço de artefatos podem impedir a preservação dos relatórios.

As permissões do token são apenas `contents: read`. O checkout não persiste
credenciais; não usamos `pull_request_target`, segredos de produção, deploy ou
publicação de releases. Execuções obsoletas da mesma referência/PR são canceladas.

## Validação no GitHub

Antes do merge, confira a aprovação de Code Review e o check obrigatório
**Build e testes** da revisão candidata. O mantenedor acompanha manualmente a CI
e a publicação no GHCR. Sua confirmação para o SHA correspondente é evidência
do resultado. Quando solicitado, consulte as etapas de validação do Wrapper,
Docker, build e PromQL, o resumo JUnit e os relatórios retidos. Registre
separadamente a CI pós-merge, a publicação no GHCR e o deployment quando
aplicáveis. O [roadmap](docs/roadmap.md#estado-atual) reúne os marcos e suas
evidências.

Para manutenção de bases e dependências, siga a
[política de tratamento de vulnerabilidades](docs/continuous-delivery.md#manutenção-preventiva-e-tratamento-de-vulnerabilidades).
O mantenedor aprova explicitamente cada aceite de risco residual por digest e
ambiente, com evidências, data de revisão e expiração.
