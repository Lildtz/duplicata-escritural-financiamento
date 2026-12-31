# Arquitetura da plataforma

As visões seguem os níveis do [C4 Model](https://c4model.com/diagrams).
O contexto descreve sistemas e participantes, os containers representam
unidades executáveis ou de dados e os componentes descrevem partes
internas. A implantação mostra onde as unidades são executadas.
Os diagramas usam Mermaid em Markdown e complementam os
[ADRs](adr/README.md) e o [roadmap](roadmap.md). Para as relações de negócio e as estruturas persistidas, consulte o [mapa de domínio e os ERDs](modelo-de-dominio-e-dados.md).

## Contexto do sistema

Nível C4 System Context · **As-Is** · As setas mostram interações existentes.
O Sacado é representado nos fatos da duplicata.

```mermaid
flowchart TB
    accTitle: Contexto do financiamento de duplicatas escriturais
    sacador["Sacador"] -->|"REST local · escrituração, aceite, recusa e Opt-out"| sig["Signatária simulada<br/>Escrituração, Registro e Agenda"]
    fin["Financiador no fluxo RDE local"] -->|"REST local · informe de Opt-in, Opt-out<br/>e solicitação e consulta da Agenda"| sig
    banco["Banco DUP<br/>Agente Financiador e análise própria"] -->|"REST legado local · autorização e consulta"| sig
    banco -->|"REST RDE local · operações individuais"| sig
    agente["Agente de Financiamento · CLI local<br/>Sessão de simulação optativa"] -->|"MCP HTTPS · simulação e planejamento confirmados"| banco
    agente -->|"inferência financeira local padrão"| ollama["Ollama local"]
    agente -->|"HTTPS optativo e consentido"| openai["OpenAI<br/>Luna · Terra exclusivo de --auto"]
    agente -->|"MCP stdio · modo regulatório independente"| regulacao["Consulta regulatória local"]
    regulacao -->|"RAG optativo · embeddings e síntese"| ollama
    fontes["Fontes regulatórias oficiais"] -->|"curadoria fora da consulta"| catalogo["Catálogo local"]
    regulacao -->|"evidências regulatórias e busca lexical offline"| catalogo
```

O participante identificado como Financiador no fluxo RDE usa as rotas
locais da Signatária. O Banco DUP tem adapters REST legado e RDE local.
O Sacador se manifesta sobre o Opt-in e pode solicitar Opt-out. O
Financiador informa o Opt-in, também pode solicitar Opt-out e solicita
ou consulta a Agenda. As duas instituições preservam seus próprios dados,
estado e mensageria. [Jornada de negócio](../README.md#negócio-e-produto) ·
[ADR 0003](adr/0003-consolidacao-papeis-signataria.md) ·
[ADR 0005](adr/0005-independencia-institucional-e-mensageria-interna.md)

## Containers atuais

Nível C4 Containers · **As-Is** · A plataforma tem três executáveis Spring Boot de serviço e CLIs locais de financiamento e de consulta regulatória.
Na Signatária, API e Worker dependem da mesma biblioteca interna de processamento
e acessam o mesmo primário PostgreSQL. Os agendadores ficam no Worker.

```mermaid
flowchart TB
    accTitle: Containers atuais do Banco DUP e da Signatária
    subgraph banco["Banco DUP"]
        dup["Financiamento API<br/>Spring Boot · JAR<br/>Simulação e planejamento em Java"]
        cli["Agente de Financiamento<br/>CLI local · bootJAR<br/>Premissas em memória na sessão de simulação"]
        cli -->|"MCP HTTPS local · simulação e planejamento após confirmação"| dup
        navegador["Navegador do operador"] -->|"HTTPS local · sessão nominal · interface optativa"| dup
        dup -->|"JPA · registro e recuperação optativos"| pgdup[("PostgreSQL próprio do Banco DUP")]
    end
    subgraph signataria["Signatária simulada"]
        sig["Signatária API<br/>Spring Boot · HTTP de negócio"]
        worker["Signatária Worker<br/>Spring Boot · agendadores e relay"]
        pg[("PostgreSQL<br/>schema escrituradora · V1 a V11")]
        sig -->|"SQL nativo via JPA · admissão idempotente da Escrituração<br/>JPA · acessos convencionais<br/>JDBC · Outbox, consultas e tempo"| pg
        worker -->|"JPA · execução<br/>SQL nativo via JPA · reserva de Escrituração<br/>JDBC · demais reservas, Outbox e tempo"| pg
        piloto[("Kafka interno<br/>piloto local optativo")]
        worker -.->|"publicação e consumo de disparos"| piloto
    end
    cli -->|"inferência financeira local"| ollama["Ollama local"]
    cli -->|"inferência financeira HTTPS opcional"| openai["OpenAI"]
    cli -->|"MCP stdio · modo regulatório com ambiente mínimo"| regulacao["Consulta regulatória · Java 21<br/>CLI ou subprocesso sob demanda"]
    regulacao -->|"busca lexical e evidências"| catalogo["Catálogo local de evidências regulatórias"]
    regulacao -->|"busca semântica optativa"| indice["Índice vetorial local reconstruível"]
    regulacao -->|"HTTP local · embeddings e síntese optativos"| ollama
    dup -->|"HTTP REST legado local<br/>GatewayRegistradoraHttp"| sig
    dup -->|"HTTP RDE local<br/>GatewayRdeHttp"| sig
```

No piloto local, a API grava a Outbox na transação de admissão. O Worker publica e
consome os disparos em Kafka. A varredura PostgreSQL mantém a recuperação. [Sequência do piloto](processamento-assincrono-escrituracao.md#piloto-com-kafka)

O Banco DUP usa modelos próprios e o mesmo transporte `RestClient` para
os adapters legado e RDE. No perfil `local`, o adapter RDE consome as operações
do Financiador de Opt-in, Opt-out, Agenda Online, resumo da Carteira e busca por IUD.
A 5.4.8 compõe essas chamadas no serviço interno da jornada. [Adapter RDE](adapter-rde-banco-dup.md) ·
[Integração legada](autorizacao-consulta.md#entrega-33--integração-http-do-banco-dup) ·
[Agenda Online](agenda-online.md) · [ADR 0003](adr/0003-consolidacao-papeis-signataria.md)

### Interface conversacional do Agente de Financiamento

O [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78) integrou os três incrementos do ADR 0025 à `main`, incluindo a navegação do Agente para a interface de registro independente do Banco DUP.

```mermaid
flowchart LR
    operador["Navegador do operador"] -->|"HTTPS local · sessão do Agente"| agente["Agente de Financiamento · modo web"]
    agente -->|"Inferência local"| modelo["Ollama · modelo simulado na fixture"]
    agente -->|"MCP HTTPS · Bearer de leitura"| dup["Financiamento API · cálculo em Java"]
    dup -->|"RDE · leitura protegida"| sig["Signatária · fotografia e Opt-in"]
    operador -->|"Após meta atingida · GET /intencoes · sessão própria do Banco DUP"| dup
```

A confirmação das premissas no Agente autoriza apenas a consulta financeira. O registro de interesse segue os controles da interface própria do Banco DUP. [ADR 0025](adr/0025-interface-conversacional-do-agente-financiamento.md) · [Capturas e reprodução](evidencias/interface-conversacional/README.md)

### Registro de intenção de financiamento

Os incrementos 1 e 2 do ADR 0024, integrados pelo PR #76, oferecem a interface optativa no próprio executável do Banco DUP. A sessão do operador pertence à cadeia web local e as operações financeiras usam o serviço transacional do incremento 1. O PostgreSQL do Banco DUP possui role e migrations próprias. A Signatária conserva a autoridade sobre o Opt-in e a fotografia.

```mermaid
sequenceDiagram
    actor Operador
    participant Agente as Agente · sessão conversacional
    participant Banco as Banco DUP · Spring MVC e Security
    participant RDE as Signatária · RDE
    participant Base as PostgreSQL próprio do Banco DUP
    opt Navegação a partir do Agente
        Operador->>Agente: Confirmar premissas do planejamento
        Agente->>Banco: Planejar via MCP HTTPS de leitura
        Banco->>RDE: Ler fotografia autorizada
        Banco-->>Agente: Resultado do planejamento
        Agente-->>Operador: Link fixo após meta atingida no recorte
        Operador->>Banco: Abrir /intencoes por GET
        Banco-->>Operador: Exigir sessão própria do Banco DUP
    end
    Operador->>Banco: Preparar composição via HTTPS e CSRF
    Banco->>RDE: Ler fotografia autorizada
    Banco->>Base: Persistir revisão imutável
    Banco-->>Operador: Exibir composição simulada
    Operador->>Banco: Registrar interesse no financiamento da revisão exibida
    Banco->>Base: Verificar autor, vínculo e estado
    alt Revisão pendente
        Banco->>RDE: Revalidar autorização e composição
        alt Opt-out efetivo ou nova leitura recusada
            Banco-->>Operador: Agenda indisponível
        else Composição revalidada
            Banco->>Base: Bloquear revisão, registrar e confirmar transação local
            Banco-->>Operador: Protocolo
        end
    else Revisão já registrada
        Banco-->>Operador: Mesmo protocolo e instante
    end
    opt Recuperar após novo login
        Operador->>Banco: Informar Agenda e referência da revisão
        Banco->>Base: Ler protocolo registrado no vínculo do operador
        Banco-->>Operador: Protocolo e instante, se autorizado
    end
```

A autenticação humana e a autorização do vínculo são independentes da credencial técnica RDE. As leituras externas da confirmação ocorrem antes da transação de escrita. [ADR 0024](adr/0024-registro-de-intencao-de-financiamento.md) · [Ativação local](../infra/local/README.md#registro-de-intenção-de-financiamento)

## Containers alvo

Nível C4 Containers · **To-Be** · Horizonte de médio prazo. **E** marca
unidade existente, **P** marca entrega planejada e **C** marca evolução
condicionada a um caso de uso ou aceite específico. O Worker da Signatária
tem imagem própria publicada no GHCR. O aceite operacional do ADR 0007
abrange o ensaio local e a entrega pós-merge.

```mermaid
flowchart TB
    accTitle: Containers alvo com mensageria isolada por instituição
    subgraph banco["Banco DUP"]
        ba["E · Banco DUP API<br/>MCP · Simulação e planejamento por escopo"]
        bw["C · Papel Worker"]
        br["E · Adapter RDE<br/>componente interno"]
        bp[("E · PostgreSQL próprio · registro optativo")]
        bk[("C · Kafka próprio")]
        ba -->|"chamada interna"| br
        bw -->|"chamada interna"| br
        ba -.->|"JDBC futuro"| bp
        bw -.->|"JDBC futuro"| bp
        bw -.->|"publicação interna"| bk
        bk -.->|"consumo Kafka"| bw
    end
    subgraph signataria["Signatária simulada"]
        sa["E · Signatária API"]
        sw["E · Signatária Worker e relay"]
        sp[("E · PostgreSQL próprio<br/>Outbox dentro da base")]
        sk[("E · Kafka próprio<br/>piloto local")]
        sa -->|"SQL nativo via JPA · comando da Escrituração<br/>JPA · acessos convencionais<br/>JDBC · Outbox"| sp
        sw -->|"JPA · execução<br/>SQL nativo via JPA · reserva de Escrituração<br/>JDBC · relay"| sp
        sw -->|"publicação Kafka"| sk
        sk -->|"consumo Kafka"| sw
    end
    subgraph ia["Agente e capacidades de IA"]
        agente["E · Agente de Financiamento · CLI local<br/>Premissas em memória na sessão de simulação"]
        ollama["E · Ollama local"]
        agente -->|"inferência financeira local"| ollama
        openai["E · OpenAI"]
        agente -->|"inferência financeira HTTPS opcional"| openai
        regulacao["E · Consulta regulatória · subprocesso sob demanda"]
        agente -->|"MCP stdio · modo regulatório com ambiente mínimo"| regulacao
        regulacao -->|"RAG optativo · embeddings e síntese"| ollama
        regulacao -->|"busca semântica optativa"| indice["E · Índice vetorial local"]
    end
    agente -->|"MCP HTTPS · simulação e planejamento após confirmação"| ba
    fontes["Documentação pública oficial"] -->|"curadoria fora da consulta"| catalogo["E · Catálogo local"]
    regulacao -->|"busca lexical offline"| catalogo
    br -->|"REST/HTTPS RDE"| sa
    classDef existente fill:#dbeafe,stroke:#2563eb,color:#172554
    classDef condicionado fill:#ffedd5,stroke:#c2410c,stroke-dasharray:4 3,color:#431407
    class ba,br,sa,sw,sp,sk,agente,ollama,openai,regulacao,catalogo,indice existente
    class bw,bp,bk condicionado
```

A Outbox é armazenamento transacional no PostgreSQL da Signatária.
O relay publica no Kafka da Signatária. O Banco DUP usa PostgreSQL próprio
no registro optativo de intenção. Kafka no Banco DUP depende de caso de uso
próprio. O transporte MCP stateless e a cadeia de segurança dedicada do
mesmo processo do Banco DUP foram integrados à `main`. A ferramenta
de simulação resolve o vínculo de negócio antes de chamar
o caso de uso diretamente em Java.
O ADR 0021, integrado à `main` pelo PR #70, usa o mesmo transporte para
expor o planejamento a clientes MCP com escopo próprio. A descoberta filtra as ferramentas e
cada execução valida o escopo antes de resolver o vínculo provisionado.
A CLI confere os schemas locais, fixa as premissas
confirmadas e valida a resposta estruturada. As fixtures HTTPS exportam
o conteúdo estruturado para o relatório de negócio estático.
[ADR 0021](adr/0021-planejamento-inteligente-de-financiamento.md#evolução-do-mcp-e-da-cli) · [Sequência da CLI](agente-financiamento.md#planejamento-de-financiamento)

O incremento 1 do ADR 0023, integrado à `main` pelo PR #74, acrescenta `--resumo` aos modos financeiros avulsos, incluindo `--auto`. A CLI formata em Java a resposta já validada e escreve o resumo em `stderr`. Uma falha na formatação preserva o JSON em `stdout` e o código de saída. [ADR 0023](adr/0023-explicabilidade-dos-resultados-financeiros.md) · [Evidências](evidencias/explicabilidade-financeira/README.md)

Regras financeiras e decisões efetivas ficam no código determinístico do Banco.
A consulta regulatória usa um catálogo revisado localmente e tem ciclo de atualização
independente. O agente aciona a consulta por MCP stdio em modo explícito, com ambiente
mínimo no subprocesso. As evidências regulatórias e sínteses ficam na jornada regulatória.
Na sessão do ADR 0017, a CLI financeira mantém somente as últimas
premissas em memória por sessão. A retomada tem comando explícito, preserva
Agenda e IUDs e passa novamente pela confirmação e pelas fronteiras financeiras.
[ADR 0017](adr/0017-memoria-conversacional-do-agente-financiamento.md) ·
[Sequência da retomada](agente-financiamento.md#sequência-da-retomada-financeira)
Os caminhos optativos do RAG estão tecnicamente aprovados, com aceite operacional
pendente para os modelos reais. [ADR 0016](adr/0016-consulta-regulatoria-local.md) ·
[Fluxo de consulta e RAG](consulta-regulatoria.md#fluxo-de-consulta-e-rag)
A CLI seleciona Ollama local por padrão e OpenAI por habilitação explícita.
A seleção foi integrada à `main` pelo PR #56, com CI pós-merge aprovada.
A publicação do merge do PR #56 falhou. O PR #58 recuperou a publicação das
três imagens da plataforma. O ADR 0018 acrescentou avaliações determinísticas do
agente financeiro e do RAG regulatório com modelos simulados na CI. Os ensaios
optativos foram isolados da CI. Os ensaios OpenAI usaram dados fictícios, MCP
HTTPS e RDE simulado. A política exige reserva prévia de chamadas, tokens de
entrada e saída e custo monetário, com bloqueio antes de exceder o orçamento.
Ollama permanece como padrão local e fallback automático para provedores
faturáveis é proibido. O aceite do limite da janela, do roteiro Ollama e do RAG
com modelos reais segue pendente.
[ADR 0018](adr/0018-ai-evals-reproduziveis.md)
[Recuperação do GHCR](continuous-delivery.md#aceite-operacional-da-recuperação-do-ghcr) ·
[ADR 0015 e evidências](adr/0015-provedores-llm-agente-financiamento.md#integração-publicação-e-aceite-operacional)
[Condicionantes do MCP](roadmap.md#mcp-server) ·
[ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md) ·
[ADR 0015](adr/0015-provedores-llm-agente-financiamento.md) ·
[ADR 0005](adr/0005-independencia-institucional-e-mensageria-interna.md) ·
[ADR 0006](adr/0006-publicacao-duravel-e-idempotencia.md) ·
[ADR 0007](adr/0007-topologia-operacional-api-worker.md)

As fronteiras de confiança do agente financeiro e da consulta regulatória,
integradas à `main` pelo PR #68, estão no [diagrama do ADR 0020](adr/0020-seguranca-e-guardrails-de-ia.md#fronteiras-de-confiança).

O modo automático, integrado à `main` pelo PR #72, descobre as ferramentas
financeiras autorizadas via MCP HTTPS. O fluxo OpenAI interpreta o pedido em
uma geração, e a CLI vincula a decisão ao catálogo autenticado. O consentimento
para o envio externo antecede a interpretação. A confirmação da operação autoriza
a chamada ao Banco DUP, que aplica as regras financeiras determinísticas.
Ollama local é o padrão. A seleção explícita de Terra é exclusiva de `--auto`
e usa a tarifa do modelo dentro do teto padrão de US$ 0,05.
[ADR 0022](adr/0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md#piloto-assistido-com-terra)

```mermaid
sequenceDiagram
    actor Pessoa
    participant CLI as Agente de Financiamento
    participant Banco as Banco DUP por MCP HTTPS
    participant Modelo as OpenAI Responses · Luna ou Terra
    Pessoa->>CLI: --auto e perfil explícito de OpenAI
    CLI->>CLI: Seleciona a tarifa e dimensiona o orçamento de US$ 0,05
    Pessoa->>CLI: Pedido fictício e ENVIAR
    CLI->>Banco: tools/list com credencial autenticada
    Banco-->>CLI: Catálogo autorizado
    CLI->>Modelo: Contagem da entrada e do formato da decisão
    CLI->>CLI: Verificação do uso e reserva prévia
    CLI->>Modelo: Geração única da decisão
    Modelo-->>CLI: Intenção, decisão, motivo e premissas
    CLI->>CLI: Conferência da decisão, do catálogo e do contrato MCP
    alt Proposta válida
        CLI-->>Pessoa: Operação e premissas congeladas
        Pessoa->>CLI: SIM
        CLI->>Banco: tools/call com a proposta confirmada
        Banco-->>CLI: Resultado da operação calculado em Java
        CLI->>CLI: Validar resposta contra o contrato e as premissas
        CLI-->>Pessoa: JSON validado em stdout
        opt Com --resumo
            CLI-->>Pessoa: Resumo Java ou aviso sanitizado em stderr
        end
    else Abstenção ou bloqueio
        CLI-->>Pessoa: Orientação local
    end
```

## Componentes internos

Nível C4 Components · **As-Is** · As setas representam chamadas,
dependências de código ou colaboração entre componentes na instituição
indicada. Cada executável tem um subprojeto Gradle. As capacidades da Signatária
ficam na biblioteca interna `duplicata-escritural-signataria-processamento`.

### Banco DUP

```mermaid
---
config:
  flowchart:
    nodeSpacing: 24
    rankSpacing: 36
---
flowchart TB
    accTitle: Componentes de financiamento no Banco DUP
    subgraph banco["Banco DUP · financiamento-api"]
        concentracao["Concentração<br/>nominal histórica"] --> motor["Motor de<br/>elegibilidade"]
        concentracao --> agendas["Histórico<br/>de Agendas"]
        concentracao --> analisador["Analisador de<br/>concentração por Sacado"]
        elegibilidade["Avaliação por<br/>página legada"] --> motor
        elegibilidade --> consulta["Consulta<br/>autorizada"]
        agendas -->|"modelos"| consulta
        consulta --> porta["Porta<br/>GatewayRegistradora"]
        adapter["Adapter HTTP<br/>RestClient"] -.->|"implementa"| porta
        rde["GatewayRdeHttp<br/>RestClient"] -.->|"implementa"| portarde["Porta<br/>GatewayRde"]
        jornada["Serviço da jornada RDE"] --> portarde
        triagem["Triagem nominal<br/>por IUD"] --> jornada
        triagem --> motor
        selecao["Seleção nominal<br/>por IUDs"] -->|"lote de IUDs"| jornada
        selecao --> motor
        selecao --> analisador
        simulacao["Simulação de<br/>desconto"] -->|"uma leitura em lote"| jornada
        simulacao -->|"fotografia consultada"| selecao
        simulacao --> desconto["Motor de<br/>desconto"]
        simulacao --> custos["IOF e tarifa<br/>por operação"]
        planejamento["Planejamento interno<br/>de financiamento"] -->|"uma leitura em lote"| jornada
        planejamento -->|"fotografia consultada"| selecao
        planejamento --> analisador
        planejamento --> desconto
        planejamento --> custos
        liquidacoes["Histórico de<br/>liquidações"]
        exposicao["Exposição<br/>de crédito"]
    end
    adapter -->|"REST legado local"| externa["Signatária · API externa"]
    rde -->|"REST RDE local"| externa
```

Liquidações e exposição avaliam posições simuladas próprias. A consulta
mantém falhas tipadas e o isolamento do modelo do Banco. O adapter
`GatewayRegistradoraHttp` atende à consulta legada. `GatewayRdeHttp` oferece as operações
da 5.4.7 pela porta `GatewayRde`. O serviço da 5.4.8 coordena recibos,
leituras limitadas e a composição da fotografia. [Integração legada](autorizacao-consulta.md) · [Jornada RDE](adapter-rde-banco-dup.md#jornada-do-financiador) ·
[ADR 0003](adr/0003-consolidacao-papeis-signataria.md)

A triagem nominal por IUD combina a leitura autorizada da fotografia com
o motor de elegibilidade do Banco DUP. A data comercial corresponde à
referência histórica da Agenda. [Triagem por IUD](elegibilidade-duplicatas.md#triagem-por-iud-na-agenda-online)

A seleção nominal por IUDs usa a consulta em lote da jornada RDE e aplica
o mesmo motor à fotografia autorizada. O analisador calcula a concentração
sobre o nominal selecionado. A análise histórica usa o mesmo cálculo e
continua vinculada à sua posição validada. [Seleção nominal](elegibilidade-duplicatas.md#seleção-nominal-de-múltiplos-iuds)

A simulação interna de desconto avalia as medidas dos IUDs selecionados
na mesma fotografia. O motor usa o saldo remanescente comprovado e a data
comercial da fotografia para calcular o encargo antes de tributos e tarifas.
A composição com custos usa esse resultado para calcular IOF-Crédito e
estimar o líquido quando houver tarifa informada e base fiscal suficiente.
A jornada vertical verifica o cálculo completo pela fronteira HTTP da
Signatária e o bloqueio da simulação pelo Opt-out durante a leitura.
[ADR 0012](adr/0012-simulacao-de-desconto-de-duplicatas.md) ·
[Evidências](roadmap.md#simulação-de-desconto-de-duplicatas-escriturais)

O planejamento interno compara composições de até dez IUDs informados para
atingir um valor líquido estimado dentro dos limites do pedido. O serviço
avalia a evidência financeira pelos critérios da simulação e calcula os
custos por composição na mesma fotografia autorizada.
[ADR 0021](adr/0021-planejamento-inteligente-de-financiamento.md)

### Signatária

```mermaid
---
config:
  flowchart:
    nodeSpacing: 24
    rankSpacing: 36
---
flowchart TB
    accTitle: Componentes de escrituração e registro na Signatária
    subgraph signataria["Signatária · biblioteca de processamento"]
        agenda["Agenda<br/>e fotografia"] -->|"Opt-in original"| opt["Opt-in e Opt-out<br/>fila comum"]
        agenda -->|"projeta fatos da emissão"| escritura["Escrituração<br/>e cadastro"]
        agenda -->|"consulta evidência categórica e financeira (local)"| disponibilidade["Disponibilidade"]
        opt -->|"cadastro"| escritura
        disponibilidade -.->|"depende do tipo Cnpj"| escritura
        legado["Consulta<br/>legada"] -->|"projeção"| escritura
    end
```

O worker da Agenda coordena as chamadas à Escrituração e ao catálogo
simulado de Disponibilidade e aplica a regra de pertença à fotografia.
A seta tracejada representa dependência de código no tipo `Cnpj`. A
Disponibilidade usa referências de identidade ao consultar seu catálogo.
A colaboração com Opt-in ocorre na mesma transação PostgreSQL, inclusive
sob Opt-out concorrente. A Carteira lógica e as projeções nominal e
financeira pertencem à Agenda. As duas consultas HTTP reutilizam essas
projeções na transação protegida pelo Opt-in original.
[Projeção estrutural](agenda-online.md#projeção-estrutural-da-carteira-e-unidades) ·
[Fotografia financeira](agenda-online.md#fotografia-financeira) ·
[Autorização e concorrência](agenda-online.md#autorização-e-concorrência) ·
[ADR 0007](adr/0007-topologia-operacional-api-worker.md)

## Implantação local

Nível C4 Deployment · **As-Is** · O Compose base provisiona PostgreSQL.
O Compose opcional de monitoramento provisiona Prometheus e Grafana
numa rede bridge própria. As aplicações são mostradas como processos no
host, conforme o roteiro local. As imagens publicadas também podem ser
executadas separadamente. As setas mostram o início da conexão.

```mermaid
flowchart TB
    accTitle: Implantação local atual com dois projetos Docker Compose
    subgraph host["Host · aplicações executadas fora dos dois Compose"]
        ba["Banco DUP · JVM · 8080"]
        sa["Signatária API · JVM · 8081"]
        sw["Signatária Worker · JVM · 8082"]
        ba -->|"HTTP REST legado"| sa
    end
    subgraph base["Compose base · rede padrão"]
        pg[("postgres-escrituradora<br/>volume persistente")]
    end
    subgraph obs["Compose opcional · rede monitoramento"]
        prom["Prometheus"]
        gra["Grafana"]
        gra -->|"HTTP · datasource"| prom
    end
    sa -->|"JPA e JDBC · 5432 por padrão"| pg
    sw -->|"JPA, SQL nativo via JPA e JDBC · 5432 por padrão"| pg
    prom -->|"HTTP · métricas via host.docker.internal"| ba
    prom -->|"HTTP · métricas via host.docker.internal"| sa
    prom -->|"HTTP · métricas via host.docker.internal"| sw
```

[Roteiro local](../infra/local/README.md) · [Compose base](../infra/local/docker-compose.yml) ·
[Compose de monitoramento](../infra/local/docker-compose.monitoramento.yml) ·
[ADR 0007](adr/0007-topologia-operacional-api-worker.md)

### Observabilidade de IA e correlação distribuída

As CLIs registram métricas de inferência, etapas de jornada e motivos fixos de bloqueio em snapshots OpenMetrics optativos. O replay usa uma TSDB separada. O ensaio consolidado reúne somente os contadores de bloqueio das fixtures. Spans podem acompanhar a captura da JVM em JSONL. O contexto W3C correlaciona as interações via MCP HTTPS até as chamadas RDE e via MCP stdio no subprocesso regulatório.

```mermaid
flowchart LR
    agente["CLI do agente"]
    banco["API Banco DUP"]
    sig["API Signatária"]
    reg["CLI regulatória"]
    snap["Snapshots OpenMetrics por JVM"]
    consolidado["Contadores por jornada e motivo das fixtures simuladas"]
    tsdb["Prometheus de replay · TSDB isolada"]
    gra["Grafana · Observabilidade de IA"]

    agente -->|"MCP HTTPS · traceparent"| banco
    banco -->|"RDE HTTP · traceparent"| sig
    agente -->|"MCP stdio · traceparent em params._meta"| reg
    agente -.->|"Coleta optativa · etapas e motivos fixos"| snap
    reg -.->|"Coleta optativa · etapas e motivos fixos"| snap
    snap -->|"Importação por promtool"| tsdb
    snap -->|"Replay consolidado dos guardrails"| consolidado
    consolidado -->|"Importação por promtool"| tsdb
    tsdb -->|"Datasource Prometheus"| gra
```

[ADR 0019](adr/0019-observabilidade-de-ia.md) · [ADR 0020](adr/0020-seguranca-e-guardrails-de-ia.md#incremento-4--observabilidade-e-consolidação) · [Reprodução no Grafana](observabilidade-ia.md) · [Spans sanitizados](evidencias/observabilidade/correlacao.md)

## Implantação futura

Nível C4 Deployment · **To-Be** · As redes são fronteiras conceituais, ainda
sem provisionamento. A API e o Worker da Signatária têm imagens próprias.
O PostgreSQL da interface optativa faz parte da topologia local do Banco DUP.
Seu provisionamento remoto e a adoção de Kafka continuam condicionados.

```mermaid
flowchart TB
    accTitle: Implantação futura com redes institucionais independentes
    subgraph banco["Rede do Banco DUP"]
        b["Banco DUP API<br/>worker condicionado"]
        bo["Observabilidade própria"]
        bi[("PostgreSQL e Kafka próprios<br/>condicionados")]
        bo -.->|"métricas"| b
        b -.->|"JDBC e Kafka quando adotados"| bi
    end
    subgraph sig["Rede da Signatária"]
        a["API Signatária"]
        w["Signatária Worker e relay<br/>imagem própria"]
        p[("PostgreSQL<br/>processamentos e Outbox")]
        k[("Kafka interno")]
        so["Observabilidade própria"]
        a -->|"JPA e JDBC"| p
        w -->|"JPA, SQL nativo via JPA e JDBC"| p
        w <-->|"publicação e consumo Kafka"| k
        so -.->|"métricas"| a
        so -.->|"métricas"| w
    end
    b -->|"REST/HTTPS RDE · endpoint externo"| a
```

Os papéis da Signatária compartilham a base da própria instituição e
validam o mesmo schema. Migrations têm um responsável único de
implantação. O ensaio local verificou a saúde dos dois executáveis e a
drenagem ativa da varredura da Escrituração. O corte temporal de Escrituração
e Outbox permanece conjunto. O deployment remoto segue postergado.
[ADR 0005](adr/0005-independencia-institucional-e-mensageria-interna.md) ·
[ADR 0007](adr/0007-topologia-operacional-api-worker.md) ·
[ADR 0010](adr/0010-autoridade-temporal-distribuida-da-signataria.md)

## Diagramas na Wiki

Os cinco blocos Mermaid foram publicados na Wiki e a renderização foi conferida no GitHub. Cada bloco identifica a origem e aponta para a seção do Markdown versionado. Ao atualizar a Wiki, copie o bloco integral da versão integrada à `main` e confira a igualdade antes da publicação autorizada. As sequências e os ERDs completos permanecem nos guias técnicos. [Wiki visual](https://github.com/Lildtz/duplicata-escritural-financiamento/wiki) · [Renderização de diagramas no GitHub](https://docs.github.com/en/get-started/writing-on-github/working-with-advanced-formatting/creating-diagrams)
