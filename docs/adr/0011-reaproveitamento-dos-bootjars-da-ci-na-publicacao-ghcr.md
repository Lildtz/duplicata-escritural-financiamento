# ADR 0011 — Reaproveitamento dos bootJARs da CI na publicação GHCR

**Status:** Aceito em Architecture Review, implementado na `main` e com aceite operacional aprovado pelo mantenedor.

**Data de aprovação:** 2026-12-15

## Contexto

A CI executa o build Gradle completo das duas aplicações e os testes PromQL. Antes deste ADR, a publicação recompilava cada `bootJar` em um runner separado, com nova resolução de dependências pelo Gradle. No merge `000cdd8`, a Signatária recebeu HTTP 429 durante a resolução de dependências. A primeira reexecução do job recuperou a entrega e preservou o digest do Banco DUP. [CI do merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49614991344) · [Publicação e recuperação](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49616139520)

O objetivo é empacotar os binários da execução aprovada uma única vez, preservando a compilação autônoma para usos locais e a separação de permissões entre CI e publicação.

## Alternativas

| Alternativa | Avaliação |
| --- | --- |
| Recompilar no workflow de publicação | Mantém a origem no checkout e o JDK fixado por digest, ao custo de uma segunda compilação e novas requisições ao Maven Central. A recuperação operacional já cobre as falhas transitórias comprovadas. |
| Transferir os bootJARs da CI aprovada | Elimina Gradle e Maven do empacotamento para o GHCR. Exige vincular os binários à tentativa de origem e passa a depender da disponibilidade dos artefatos. |
| Construir e transferir imagens completas pela CI | Permite analisar a própria imagem produzida pela CI, com transferência e armazenamento maiores e empacotamento OCI dentro do workflow obrigatório. Os bootJARs atendem ao objetivo com menos mudança. |

## Decisão

### Produção na CI

O job obrigatório **Build e testes** mantém o build completo e o PromQL. Após o sucesso das verificações, somente o `push` na `main` do próprio repositório arquiva o `bootJar` exato de cada aplicação. Cada artefato imutável contém um `app.jar` e um manifesto de origem. O nome inclui aplicação, SHA completo, ID da execução e número da tentativa. O manifesto repete essa identidade e registra o SHA-256 do JAR e o digest do JDK de build. A coleta usa a saída declarada pela tarefa `bootJar`. Falha de coleta ou upload impede uma CI de entrega verde. Os artefatos têm retenção inicial de sete dias, como as evidências atuais. [Artefatos do GitHub Actions](https://docs.github.com/en/actions/tutorials/store-and-share-data) · [Imutabilidade dos artefatos](https://github.com/actions/upload-artifact#not-uploading-to-the-same-artifact)

O build que produz os JARs de entrega usa o JDK 21 Temurin da base de build já aprovada por digest. Esse JDK fica disponível no runner da CI. O Gradle usa a mesma instalação como JVM de execução e toolchain de compilação. Assim, a CI executa o Wrapper e seus testes verticais uma vez, no runner que já dispõe de Docker. A equivalência do toolchain efetivo é um critério de aceite, pois o `setup-java` atual declara apenas a versão principal. [Toolchains do Gradle](https://docs.gradle.org/current/userguide/toolchains.html)

### Origem e integridade na publicação

1. Preserve a autorização atual de `workflow_run` concluído e bem-sucedido, originado pelo workflow `CI` em `.github/workflows/ci.yml`, por `push` na `main` do mesmo repositório. Valide a ancestralidade do SHA e confira o checkout. Confirme pela API o ID e a tentativa indicados no evento, o SHA e a conclusão do check **Build e testes** nessa tentativa. Eventos de PR, fork e execução manual continuam recusados. [Evento workflow_run](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_run) · [API de tentativas](https://docs.github.com/en/rest/actions/workflow-runs#get-a-workflow-run-attempt)
2. Para uma tag ainda ausente, selecione por ID o único artefato da aplicação com o nome esperado dentro da execução validada. A API lista por execução, de modo que o nome e o manifesto devem coincidir com a tentativa do evento. Confirme a associação ao repositório e SHA, a validade e o digest SHA-256 do arquivo de transporte. Aceite apenas os dois arquivos regulares esperados, e valide a aplicação e o SHA-256 do JAR antes de montar o contexto. O consumidor trata o pacote como dados. A proveniência decorre da execução autorizada no GitHub e da proteção da `main`. Os hashes verificam integridade. Qualquer divergência no digest do arquivo ou no hash do JAR interrompe o fluxo. [API de artefatos](https://docs.github.com/en/rest/actions/artifacts)
3. Use ações fixadas por SHA e o `GITHUB_TOKEN` efêmero, com `actions: read` apenas nos jobs que consultam ou baixam artefatos. Preserve `packages: write` no job de publicação, a validação de origem antes da autenticação no GHCR, o isolamento das credenciais e a vinculação de cada binário a uma aplicação. O download de artefatos pode seguir a URL temporária fornecida pelo GitHub sem encaminhar o token de leitura ao destino. O token do GHCR permanece restrito às operações de registro. Só o JAR verificado entra no contexto Docker.

### Empacotamento e publicação

A publicação usa o Dockerfile do checkout autorizado. O BuildKit recebe um contexto principal isolado e substitui o estágio existente `build` por um contexto local contendo apenas o JAR verificado. O contexto principal fica sem Wrapper e fontes, de modo que uma invocação incorreta falha antes de compilar. O build Docker local continua usando o comando atual e o estágio Gradle a partir do código-fonte, com bases fixadas por digest. [Contextos adicionais do Buildx](https://docs.docker.com/reference/cli/docker/buildx/build/#additional-build-contexts---build-context)

Preserve a validação da base JRE, da plataforma `linux/amd64`, do usuário `10001:10001` e dos rótulos OCI de origem, revisão e criação. Confirme o hash do JAR dentro da imagem empacotada. O Trivy continua examinando a imagem efetiva sem socket Docker e bloqueia vulnerabilidades críticas e exige inventário Java e evidência de scan válidos. Preserve a concorrência por SHA, o isolamento dos dois jobs da matriz, as consultas de tag antes do build e do push, em que apenas HTTP 404 com código de ausência conhecido habilita criação, a tag `sha-<SHA completo>`, a verificação do digest de configuração após o push e a confirmação do digest no GHCR. Registre a execução e tentativa da CI, ID do artefato, hash do JAR, execução de publicação e digest OCI.

### Indisponibilidade e recuperação

Artefato ausente, expirado, ambíguo, indisponível ou divergente encerra a publicação da imagem ausente, com diagnóstico por aplicação e sem push. O fluxo segue vinculado à tentativa autorizada. Uma reexecução aprovada da publicação pode usar o mesmo artefato dentro da retenção. Após a expiração, a publicação original continua bloqueada para a imagem ausente.

Reexecutar a CI para recuperar artefatos expirados exige autorização específica. A nova tentativa deve ser elegível e emitir seu próprio evento de autorização, vinculado ao SHA, à execução e à tentativa que gerou os artefatos. Se não houver uma CI elegível para o SHA original, uma entrega posterior segue pela `main`, com a tag do novo SHA. A imagem já publicada mantém seu digest. Retry e cache adicionais na publicação ficam postergados.

Uma tag existente segue a validação atual por digest e o scan antes de confirmar a reutilização. Esse caminho preserva publicações parciais e registra a origem comprovável do digest existente, sem atribuir sua produção a um artefato de outra tentativa.

## Transição e critérios de aceite

1. Introduzir primeiro os artefatos na CI e confirmar a coleta dos dois arquivos executáveis com o JDK esperado, o escopo de upload e a identidade da tentativa.
2. Ativar o consumidor depois de comprovar a origem e os hashes. Verificar rejeição de PR, fork, execução manual, tentativa diferente do mesmo run, SHA incorreto, troca de aplicação e artefato ausente, expirado ou corrompido. Mesma revisão com novo CI só é elegível pelo evento autorizado dessa nova tentativa.
3. Revalidar `docker build` e o Compose local em checkout limpo. No workflow de publicação, demonstrar que o empacotamento conclui com o JAR verificado sem invocar Gradle ou resolver dependências Maven. Conferir scan, reaproveitamento de tag, os dois manifestos no GHCR e a cadeia de evidências até a CI.

## Impactos documentais

- Atualizar `docs/continuous-delivery.md` com origem, permissões, cadeia de digests, retenção e recuperação. Preservar as evidências históricas do fluxo de recompilação.
- Após aprovação, registrar o ADR 0011 no índice e acompanhar no roadmap a implantação em dois incrementos. Revisar a seção de contêineres e CI do README para explicar a origem das imagens publicadas e os comandos locais.
- Após integração e, conforme autorização, refletir a decisão nas páginas **Arquitetura** e **Estado e roadmap** da Wiki.

## Encerramento e aceite operacional

| Incremento | PR e merge na `main` | CI do PR | CI de push | Publicação no GHCR |
| --- | --- | --- | --- | --- |
| Produção dos bootJARs | [PR #34](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/34), [`5330b9a`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/5330b9abb0ab6840f796aa417ebb787da5d3eddd) | [49626131493](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49626131493) | [49627751353](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49627751353) | [49628857979](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49628857979), ainda com recompilação |
| Consumo na publicação | [PR #35](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/35), [`eef63da`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/eef63dafb143853de4920bc1af5a1684df3c0696) | [49634767521](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49634767521) | [49636638656](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49636638656) | [49637730870](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49637730870), com bootJARs da CI |

Os checks **Build e testes** passaram. No incremento 1, a tentativa 1 do CI de push arquivou os dois bootJARs com retenção de sete dias. A validação conferiu a identidade da tentativa, os SHA-256 dos ZIPs e dos JARs e o digest do JDK. O PR #35 registra os testes das guardas, o ensaio de consumo dos dois artefatos do PR #34 com respostas simuladas da API e a validação do Compose local. [Evidências da revisão do PR #35](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/35)

No incremento 2, a publicação autorizou a tentativa 1 do CI `49636638656` e criou as duas imagens para `sha-eef63dafb143853de4920bc1af5a1684df3c0696`. O aceite conferiu os registros de publicação, o inventário de SO e Java do Trivy sem achados críticos, os manifestos e as configurações no GHCR e o SHA-256 de `/app/app.jar` nas imagens publicadas. O empacotamento levou cerca de 6 s no Banco DUP e 8 s na Signatária, frente a cerca de 55 s e 58 s na execução com recompilação do PR #34. O build completo continua na CI. [Digests e medição](../continuous-delivery.md#aceite-operacional-do-adr-0011)

O deployment remoto permanece postergado. As páginas **Arquitetura** e **Estado e roadmap** da Wiki foram atualizadas em candidata local, com publicação pendente.
