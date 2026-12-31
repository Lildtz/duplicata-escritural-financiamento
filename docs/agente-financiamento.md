# Agente local de financiamento por MCP

A CLI descobre `simular_desconto_duplicatas` por HTTPS e confere os schemas contra o contrato local versionado. Fornece o pedido e a definição local ao provedor selecionado e valida os argumentos propostos. A identidade, a autorização e a simulação pertencem ao Banco DUP. [ADR 0014](adr/0014-agente-local-de-financiamento.md) · [ADR 0015](adr/0015-provedores-llm-agente-financiamento.md) · [ADR 0020](adr/0020-seguranca-e-guardrails-de-ia.md)

A seleção de provedores foi integrada à `main` pelo PR #56, com CI pós-merge aprovada. Execute a CLI pelo bootJAR do módulo. O PR #58 recuperou a publicação das três imagens da plataforma após a falha do PR #56. O ADR 0018 registra simulação confirmada, retomada e equivalência com o pedido completo em ensaio real com OpenAI, MCP HTTPS e RDE simulado. Após ajuste no prompt, a abstenção passou em um ensaio focado. Os cenários usam dados fictícios e a confirmação é fornecida pela fixture. A tentativa com Ollama foi interrompida por pressão de memória antes da primeira inferência. O roteiro local e a verificação no limite da janela seguem pendentes. [Evidências dos ensaios](adr/0018-ai-evals-reproduziveis.md#aceite-operacional) · [Evidências da integração](adr/0015-provedores-llm-agente-financiamento.md#integração-publicação-e-aceite-operacional) · [Aceite da recuperação](continuous-delivery.md#aceite-operacional-da-recuperação-do-ghcr)

[Glossário do projeto](glossario.md)

## Modo web local

Os três incrementos do modo web local do ADR 0025 foram integrados à `main` pelo [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78). O aceite operacional com modelos reais segue pendente. Execute o mesmo bootJAR com `--web` e acesse `https://127.0.0.1:8443/conversa` após configurar TLS e a conta do Agente. A operação proposta e suas premissas são apresentadas antes de **Confirmar e consultar**. A referência vale cinco minutos. Cancelamento, expiração ou indisponibilidade encerram o pedido e permitem iniciar outro.

Após uma simulação válida, escreva a condição que deseja mudar e escolha **Retomar simulação**. Confira as condições reaproveitadas e confirme a nova consulta. Para trocar a Agenda ou as Duplicatas, use **Enviar pedido completo**. **Limpar premissas da sessão** descarta o contexto e qualquer proposta pendente. A explicação em português usa a resposta MCP validada em Java. A fixture de evidência identifica o modelo de IA simulado na tela. [ADR 0025](adr/0025-interface-conversacional-do-agente-financiamento.md) · [Configuração local](../infra/local/README.md#interface-conversacional-do-agente) · [Capturas e reprodução](evidencias/interface-conversacional/README.md)

Quando o planejamento atinge a meta, use **Abrir registro de interesse no Banco DUP** para continuar na interface do Banco DUP. Use a conta própria do banco, informe as premissas e confirme a revisão calculada ali para receber um protocolo. A confirmação do planejamento no Agente autoriza apenas a consulta. [Jornada integrada e reprodução](evidencias/interface-conversacional/registro/README.md)

## Execução

1. Habilite o MCP do Banco DUP no perfil `local` conforme a [configuração do ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md#configuração-local).
2. Configure a confiança da JVM do agente com o certificado público do servidor ou sua CA. A validação inclui o IP `127.0.0.1` no SAN do certificado. Se usar um truststore dedicado, mantenha-o fora do repositório e selecione-o pelo mecanismo JSSE da JVM do agente.
3. Forneça o access token OAuth em `AGENTE_MCP_ACCESS_TOKEN` no ambiente do processo do agente. O token precisa ter a audiência canônica do recurso e o escopo `financiamento.simular_desconto`. Use `AGENTE_MCP_RECURSO` se a porta local diferir de 8080.
4. Selecione o provedor conforme a configuração abaixo.
5. Execute `java -jar` com o bootJAR do módulo. Digite o pedido em uma linha, confira os argumentos exibidos e digite `SIM` para confirmar. Qualquer outra resposta encerra a jornada antes da simulação.

Exemplo de pedido fictício com dados da fixture. “Quero simular o desconto da duplicata de IUD 00000000000000000001 na agenda agenda-fixture, com taxa de 2% ao mês. O enquadramento do IOF é REGIME_GERAL_PJ e a tarifa é desconhecida.”

Confira cada premissa exibida. Uma proposta formalmente válida pode conter
um valor inferido ou inventado pelo modelo. Propostas incompletas ou
incompatíveis encerram o turno antes do `SIM`.

A CLI exibe o conteúdo estruturado validado em `stdout`. Confere a Agenda,
os IUDs e as premissas devolvidas contra a proposta confirmada. Falhas usam o
código do Banco DUP e uma mensagem local. Uma resposta incompatível encerra o
turno com `RESPOSTA_MCP_INVALIDA` sem saída financeira.
Avisos e confirmação usam `stderr`. Os limites são 4 KiB de pedido em UTF-8,
1.024 tokens de saída do modelo, 30 s compartilhados entre a descoberta MCP e
a interpretação, 23 s para a ferramenta e 70 s de processamento ativo. A
descoberta reduz o tempo disponível para o modelo. Se o prazo inicial se
esgotar, a jornada encerra com `TEMPO_MODELO_ESGOTADO` antes de confirmar.
A espera pela confirmação fica fora do prazo ativo. Uma solicitação permite
até uma chamada ao modelo e até um `tools/call`,
sem reenvio automático.

A descoberta usa apenas o Bearer MCP. A configuração desabilita os logs do SDK MCP e fixa `McpSchema` e `McpClientSession` em `OFF`, inclusive quando o pacote `io.modelcontextprotocol.spec` opera em DEBUG. O teste identificou que `McpClientSession` também pode registrar o schema recebido. A CLI usa mensagens fixas para falhas, pois exceções do SDK podem conter conteúdo remoto.

## Planejamento de financiamento

O modo de planejamento está integrado à `main` pelo PR #70. Use `java -jar JAR_DO_AGENTE --planejar` para um pedido independente. O token para a audiência MCP precisa do escopo `financiamento.planejar_financiamento`. O token com ambos os escopos pode ser usado nos dois modos. Cada execução verifica todos os schemas do catálogo localmente e seleciona a ferramenta pelo nome.

Informe a referência provisionada da Agenda, 1 a 10 IUDs, o objetivo líquido mínimo em BRL, a taxa mensal, o regime de IOF e a tarifa, inclusive zero. Os limites opcionais são concentração nominal por Sacado em percentual e vencimento máximo individual em dias corridos. Para uma solicitação de prazo médio, esclareça o requisito antes de confirmar.

Exemplo de pedido em texto com modelo local.

> Quero receber no mínimo R$ 380 líquidos na agenda-fixture, usando os IUDs 00000000000000000002, 00000000000000000003 e 00000000000000000004. Use taxa mensal de 0%, IOF do regime geral PJ e tarifa de R$ 10. Limite cada Sacado a 60% do nominal da composição e cada vencimento a 30 dias corridos.

O JSON em uma linha passa direto à validação local e dispensa configuração de modelo.

```json
{"referenciaAgenda":"agenda-fixture","iuds":["00000000000000000002","00000000000000000003","00000000000000000004"],"valorAlvoLiquido":"380.00","taxaDescontoMensal":"0","enquadramentoIof":"REGIME_GERAL_PJ","tarifa":"10.00","concentracaoNominalMaximaPorSacado":"60","prazoMaximoDiasCorridos":30}
```

O texto passa pelo provedor escolhido e propõe uma única chamada. A abstenção encerra o turno com orientação sobre as premissas a completar, antes da descoberta MCP. Antes de digitar `SIM`, confira o objetivo, os IUDs e os custos e limites exibidos. A CLI valida o schema e a relação entre resposta, premissas e recorte antes de imprimir JSON em stdout. O planejamento é transitório. `:retomar` pertence à sessão de simulação.

O fluxo mantém os tempos e os guardrails da simulação. Texto com envio externo exige `ENVIAR` e orçamento de inferência conforme o ADR 0020. As evidências usam modelos simulados. Os ensaios de planejamento com modelos reais seguem pendentes. [Contrato e estados](adr/0021-planejamento-inteligente-de-financiamento.md#evolução-do-mcp-e-da-cli) · [Relatório e reprodução](evidencias/planejamento-financiamento/README.md)

O comando `SIM` da CLI autoriza a consulta de planejamento ou simulação. Para manifestar interesse e receber um protocolo, use a interface optativa **Registro de intenção**, com a própria conta de operador. Confira a composição exibida, guarde a referência da revisão e pressione **Registrar interesse no financiamento**. Após novo login, informe a Agenda e essa referência em **Recuperar protocolo**. [Ativação local](../infra/local/README.md#registro-de-intenção-de-financiamento) · [ADR 0024](adr/0024-registro-de-intencao-de-financiamento.md)

```mermaid
sequenceDiagram
    actor Usuario as Usuário
    participant CLI
    participant Modelo
    participant DUP as Banco DUP
    participant SIG as Signatária simulada
    Usuario->>CLI: Pedido com --planejar
    opt Pedido em texto
        CLI->>Modelo: Interpretar com schema local
        Modelo-->>CLI: Proposta única ou abstenção
    end
    CLI->>CLI: Validar argumentos e fixar premissas
    CLI->>DUP: Descobrir e conferir catálogo MCP HTTPS
    CLI-->>Usuario: Exibir premissas propostas
    Usuario->>CLI: SIM
    CLI->>DUP: Chamar planejar_financiamento
    DUP->>DUP: Validar escopo e vínculo provisionado
    DUP->>SIG: Consultar fotografia pelos IUDs via RDE
    SIG->>SIG: Revalidar Opt-in em cada leitura protegida
    SIG-->>DUP: Dados da fotografia ou falha da leitura
    opt Recorte autorizado e leitura concluída
        DUP->>DUP: Avaliar composições em Java
    end
    DUP-->>CLI: Resultado estruturado ou falha sanitizada
    CLI->>CLI: Conferir recorte, premissas e consistência
    CLI-->>Usuario: Publicar JSON validado em stdout
    opt Com --resumo
        CLI-->>Usuario: Exibir resumo Java ou aviso sanitizado em stderr
    end
```

## Seleção automática de ferramenta

Execute `java -jar JAR_DO_AGENTE --auto` e informe um pedido financeiro independente em texto. Confira o nome da operação, a Agenda, os IUDs, os custos e os limites exibidos antes de digitar `SIM`. O modelo recebe a disponibilidade das operações para a credencial. Um esclarecimento encerra o turno e permite reformular o pedido em outra execução. A confirmação autoriza a proposta exibida. Os cálculos são realizados pelo Banco DUP em Java.

Ollama local é o padrão e usa proposta de ferramenta. O modo `--auto` também aceita Luna e Terra com OpenAI selecionada explicitamente. Após `ENVIAR`, o modelo devolve intenção, decisão, motivo e premissas em uma geração. A CLI confere a disponibilidade da operação e a validade dos argumentos. Revise a fidelidade das premissas ao pedido antes de `SIM`. [ADR 0022](adr/0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md) · [Painel consolidado](evidencias/orquestracao-financeira/terra-operacional-openai.md)

A avaliação usa pedidos fictícios e cobre escolha da operação, fidelidade das premissas, abstenção e bloqueios. O Terra v4 atendeu a **36/36 critérios**. Nos 16 casos comparáveis, o Luna atendeu a 13 e o Terra a 16, com maior custo estimado e latência no Terra. A avaliação do Luna encerrou após a etapa inicial. O ensaio com Ollama real aguarda uma estação com margem de RAM e sem paginação sustentada para avaliar a qualidade das propostas e a integridade da janela de contexto. [Evolução e resultados](evidencias/orquestracao-financeira/README.md#evolução-das-avaliações) · [Pré-voo Ollama](evidencias/orquestracao-financeira/avaliacao.md#viabilidade-do-ollama)

## Resumo de negócio optativo

O incremento 1 do ADR 0023 foi integrado à `main` pelo PR #74. Use `--resumo` com o bootJAR do agente.

```powershell
java -jar JAR_DO_AGENTE --resumo
java -jar JAR_DO_AGENTE --planejar --resumo
java -jar JAR_DO_AGENTE --auto --resumo
```

Digite o pedido e confira as premissas antes de `SIM`. O resumo usa os valores e os motivos já validados e segue em `stderr`, junto das mensagens interativas. O resultado financeiro estruturado permanece em `stdout`. Em planejamento com JSON de entrada, o resumo também dispensa modelo. Em simulação, planejamento em texto ou `--auto`, o provedor continua sendo usado na interpretação original do pedido.

O resumo distingue líquido indisponível de tarifa zero, apresenta a diferença para a meta quando a resposta traz diagnóstico e informa a data da fotografia. As recusas exibem a mensagem sanitizada. Uma resposta incompatível encerra a jornada antes da apresentação. A opção pertence aos três modos avulsos. [ADR 0023](adr/0023-explicabilidade-dos-resultados-financeiros.md) · [Exemplos e reprodução](evidencias/explicabilidade-financeira/README.md)

## Sessão financeira interativa

Execute `java -jar JAR_DO_AGENTE --sessao` para enviar um pedido por linha na
mesma execução. Digite
`:retomar use taxa de 2,1% ao mês` para reaproveitar as premissas da última
simulação concluída na sessão. Confira o conjunto efetivo, incluindo os campos
reaproveitados, e digite um novo `SIM` para executar. A CLI exige a mesma Agenda
e a mesma lista ordenada de IUDs. Para trocar o recorte, envie um pedido completo.
Pedidos sem o comando de retomada são interpretados sem as premissas retidas.

Cada interação confere a descoberta MCP e valida os argumentos pelo contrato local. A chamada ao Banco DUP
revalida o acesso e relê a fotografia autorizada pelo contrato. O limite do
registro local é 2 KiB UTF-8 e abrange somente Agenda, IUDs, taxa mensal,
enquadramento de IOF e tarifa. O JSON de pedido e premissas na retomada tem até
4 KiB UTF-8. O contexto reserva 1.024 dos 4.096 tokens para a saída.

Use `:limpar` entre pedidos para descartar as premissas ou `:sair` e EOF para
encerrar. Recusa de acesso ou falha que possa representar uma recusa também
descarta o registro. A CLI escreve respostas estruturadas em stdout e mensagens ao usuário em stderr. A invocação sem `--sessao` executa um único pedido.
[ADR 0017](adr/0017-memoria-conversacional-do-agente-financiamento.md)

### Sequência da retomada financeira

```mermaid
sequenceDiagram
    actor Operador as Usuário
    participant CLI as CLI financeira
    participant LLM as Provedor de LLM
    participant DUP as Banco DUP
    participant SIG as Signatária

    Note over CLI: Sessão guarda as últimas premissas permitidas em memória
    Operador->>CLI: :retomar com as novas premissas
    CLI->>DUP: Redescobrir schema por MCP HTTPS autenticado
    DUP-->>CLI: Schema da ferramenta
    CLI->>CLI: Conferir schemas com o contrato local
    CLI->>LLM: Pedido atual, premissas retidas e definição local
    LLM-->>CLI: Proposta de argumentos
    CLI->>CLI: Validar schema, Agenda e lista ordenada de IUDs
    CLI-->>Operador: Exibir premissas efetivas e campos reaproveitados
    alt Usuário confirma com SIM
        Operador->>CLI: SIM
        CLI->>DUP: Simular com os argumentos confirmados
        DUP->>DUP: Revalidar credencial e vínculo
        opt Acesso autorizado pelo Banco DUP
            DUP->>SIG: Ler a fotografia autorizada via RDE
            SIG->>SIG: Revalidar Opt-in nas leituras protegidas
            SIG-->>DUP: Dados da fotografia ou recusa
        end
        DUP-->>CLI: Resultado estruturado ou falha
        CLI->>CLI: Validar resposta e atualizar memória conforme o resultado
        CLI-->>Operador: Resultado estruturado
    else Usuário cancela
        CLI-->>Operador: Interação cancelada
    end
```

Propostas que excedem o orçamento ou falham na validação encerram a interação
antes de pedir confirmação. Falhas cuja origem pode representar recusa também
limpam a memória. A consulta regulatória usa `--regulacao` em uma execução
própria, com MCP stdio e ambiente mínimo.
[Isolamento regulatório](consulta-regulatoria.md#fluxo-de-consulta-e-rag)

## Seleção do provedor

| Configuração externa | Comportamento |
| --- | --- |
| `AGENTE_LLM_PROVEDOR` ausente ou igual a `ollama` | Inferência local. Inicie o Ollama com `OLLAMA_NO_CLOUD=1` e `OLLAMA_HOST=127.0.0.1:11434`. Disponibilize previamente `qwen2.5:1.5b` e confira a RAM livre. A CLI usa CPU e descarrega o modelo após a resposta. |
| `AGENTE_LLM_PROVEDOR=openai` | Responses API optativa, com dados fictícios e autorização explícita. Configure `AGENTE_LLM_OPENAI_AUTORIZADO=1`, a credencial externa `OPENAI_API_KEY` e `AGENTE_LLM_OPENAI_MODELO` com `gpt-6-luna` ou `gpt-6.1-terra`. O Terra é exclusivo de `--auto`. |

A chave OpenAI por si só é inerte. Seletor vazio ou desconhecido e configuração incompleta de OpenAI encerram a CLI na inicialização. Falhas do provedor encerram a jornada sem reenvio ou troca automática.

Em cada turno OpenAI, a CLI informa o destino e as categorias de dados enviadas. Digite `ENVIAR` para autorizar a contagem de tokens e a geração. Em `:retomar`, o aviso inclui as premissas que serão reaproveitadas. Qualquer outra resposta ou EOF encerra o turno com `ENVIO_OPENAI_RECUSADO` antes de acessar o provedor e limpa as premissas retidas. A espera fica fora do prazo ativo. Após a interpretação, confira o conjunto proposto e digite `SIM` para autorizar a simulação MCP. No Ollama, a CLI pede apenas a confirmação financeira.

A sessão captura o recurso MCP, o Bearer e o provedor na inicialização. Abra outra execução para mudar o recorte de identidade ou o destino. A contagem e a geração recebem o pedido atual, as instruções, a definição local da ferramenta e, quando aplicável, as premissas fictícias retomadas. O Bearer e a chave OpenAI têm destinos distintos e o fluxo bloqueia a inclusão das credenciais configuradas no pedido externo. A classificação do texto livre como fictício depende do operador. A geração mantém `store=false`, a reserva monetária e o prazo restante. O orçamento rejeita repetições por impressões locais com sal por execução. [ADR 0020](adr/0020-seguranca-e-guardrails-de-ia.md#incremento-2--envio-externo-e-memória) · [Reserva OpenAI](adr/0018-ai-evals-reproduziveis.md#reserva-openai)

### Piloto assistido com Terra

Após autorização específica para o ensaio e com as credenciais OpenAI e MCP já provisionadas externamente, configure o processo e informe um pedido fictício.

```powershell
$env:AGENTE_LLM_PROVEDOR = 'openai'
$env:AGENTE_LLM_OPENAI_MODELO = 'gpt-6.1-terra'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '1'
java -jar JAR_DO_AGENTE --auto
```

Digite `ENVIAR` para autorizar a contagem e a geração. Confira as premissas e a operação exibidas. Digite `SIM` somente para autorizar aquela operação via MCP. A seleção de Terra em modos que interpretam pedidos fora de `--auto` é recusada antes de criar o cliente OpenAI. A escolha do modelo não muda os cálculos determinísticos do Banco DUP.

O perfil Terra reserva até US$ 0,008960 por posição de contagem e geração, com 3.072 tokens de entrada e 1.024 de saída. Sob o teto de US$ 0,05, o orçamento local comporta cinco posições. Cada invocação `--auto` recebe um pedido e pode gerar uma decisão. Ao planejar um ensaio com várias invocações, reserve o total do conjunto antes de iniciar. A exceção usada no complemento da avaliação Terra é exclusiva do executor histórico. [ADR 0018](adr/0018-ai-evals-reproduziveis.md#reserva-openai) · [Controles, custo e resultados do Terra](evidencias/orquestracao-financeira/terra-operacional-openai.md)

## Verificação

- Os contratos HTTP simulados dos dois provedores verificam o schema, o modelo, o limite de tokens, a leitura de `tool_calls` e a ausência de reenvio. Os testes também verificam seleção, credenciais fictícias, proteção dos logs e ausência de fallback. Execute `./gradlew :duplicata-escritural-agente-financiamento:test`.
- Os testes do piloto usam `OpenAiContratoTests` e `SelecaoProvedorTests`. Eles exercitam Luna e Terra, o bloqueio de Terra fora de `--auto`, o limite monetário antes da sexta contagem, a recusa de envio e o vínculo entre a proposta exibida e a chamada após `SIM`.
- A regressão da jornada usa modelo, sessão MCP e relógio simulados para verificar o orçamento compartilhado, o cancelamento e a confirmação. Execute `./gradlew :duplicata-escritural-agente-financiamento:test --tests '*JornadaSimulacaoTests'`.
- A integração HTTPS usa o endpoint real do Banco DUP, chaves efêmeras e `GatewayRde` simulado. Por padrão, o modelo também é simulado. Execute `./gradlew :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests'`.
- O ensaio com Ollama usa essa integração HTTPS e `GatewayRde` simulado. Em estação preparada conforme o ADR 0018, defina `TESTE_OLLAMA_LOCAL=1` e execute `./gradlew --offline :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.executaDemonstracaoComOllamaLocal' --rerun` fora da CI. Consulte as medições por caso no relatório JUnit. A CI exclui a tag `modelo-real` mesmo com a opção de demonstração. [Roteiro e limites](adr/0018-ai-evals-reproduziveis.md#roteiro-optativo-do-incremento-3)

A validação vertical completa inclui a Signatária real da fixture e a fronteira RDE. As evidências desse fluxo constam no [ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md#validação-vertical).

Os guardrails financeiros do ADR 0020 foram integrados à `main` pelo [PR #68](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/68). Com a coleta optativa ativa, os bloqueios publicam motivos fixos. A confirmação da proposta e o consentimento de envio externo têm motivos distintos. As capturas verificam as premissas exibidas e o efeito de cada decisão sobre a chamada financeira. [Motivos de bloqueio](observabilidade-ia.md#motivos-de-bloqueio) · [Capturas financeiras](evidencias/guardrails/consolidacao.md#capturas-do-incremento-1)

## Consulta regulatória

Gere o JAR do agente com `:duplicata-escritural-agente-financiamento:bootJar` e instale o servidor com `:duplicata-escritural-regulacao-mcp:installDist`. Execute `java -jar JAR_DO_AGENTE --regulacao DIRETÓRIO_DA_DISTRIBUIÇÃO`, indicando o diretório instalado que contém `lib`. Em stdin, envie uma linha JSON, por exemplo `{"pergunta":"lei art. 3","dataReferencia":"2019-04-20"}`. As opções de inicialização documentadas no servidor podem seguir o diretório.

O modo explícito negocia MCP stdio, valida a entrada e a saída pelos schemas publicados e imprime o resultado estruturado em stdout. O ambiente do subprocesso contém apenas variáveis de sistema necessárias no Windows e diretórios temporários. Para ativar um catálogo externo, passe `--catalogo DIRETÓRIO --catalogo-sha256 DIGEST_APROVADO` após o diretório da distribuição e obtenha o digest do registro de revisão independente. A consulta lexical é o padrão. A síntese pode ser solicitada com `"sintetizar":true` e usa o Ollama local do servidor. O modo financeiro usa sua própria configuração, modelo e sessão MCP. [Revisão do catálogo](consulta-regulatoria.md#revisão-do-catálogo)

O agente aceita até 4 KiB na linha de entrada e 64 KiB por mensagem de resposta. O intercâmbio tem prazo total de 40 s. Se a troca terminar dentro desse prazo, o agente fecha stdin e força o encerramento caso o servidor continue ativo. Se a troca travar, o agente força o encerramento quando o prazo expirar. Falhas de protocolo ou indisponibilidade encerram o comando com código diferente de zero. Abstenções e falhas da síntese preservam a representação estruturada do servidor. [Contrato e execução do servidor](consulta-regulatoria.md#servidor-mcp-stdio)
