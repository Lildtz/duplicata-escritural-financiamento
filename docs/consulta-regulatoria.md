# Consulta regulatória local

Os três incrementos do [ADR 0016](adr/0016-consulta-regulatoria-local.md#encerramento-da-entrega) estão integrados à `main`. A busca lexical offline retorna notas autorais sobre Opt-in, Opt-out e Agenda Online com referências às fontes oficiais. A busca semântica e a síntese são optativas e têm aceite operacional com modelos reais pendente.

O ADR 0018 automatizou seis cenários com dados fictícios de RAG e cinco
verificações de orçamento insuficiente antes da primeira solicitação HTTP.
A CI executa esses casos com modelos simulados. A avaliação operacional da
busca semântica aguarda o modelo de embeddings aprovado
(`embeddinggemma:300m-qat-q4_0`). A síntese com Ollama aguarda execução em
condições de memória e paginação adequadas.
[Dataset e evidências](adr/0018-ai-evals-reproduziveis.md#evidências-do-incremento-2) ·
[Aceite operacional local](adr/0018-ai-evals-reproduziveis.md#retomada-do-aceite-operacional-local)

[Glossário do projeto](glossario.md)

## Fluxo de consulta e RAG

O RAG (geração aumentada por recuperação) usa as evidências regulatórias selecionadas como contexto para a síntese. A consulta começa pela busca lexical, com busca semântica optativa quando os termos não encontram correspondência.

```mermaid
flowchart TD
    accTitle: Consulta regulatória e caminhos optativos do RAG
    cli["CLI regulatória"] --> lexical["Busca lexical e verificação da cobertura temporal"]
    agente["Agente · invocação --regulacao"] -->|"MCP stdio · subprocesso com ambiente mínimo"| lexical
    digest["Digest aprovado fora do diretório candidato"] --> integridade["Conferir integridade e estrutura"]
    candidato["TSV do diretório candidato"] --> integridade
    integridade -->|"edição incompatível"| recusado["Encerrar antes da consulta"]
    integridade -->|"edição válida"| catalogo["Catálogo aprovado na inicialização"]
    catalogo --> lexical
    lexical -->|"evidências com cobertura aplicável"| fichas["Evidências regulatórias rastreáveis"]
    lexical -->|"sem correspondência lexical e com índice configurado"| semantica["Busca semântica · data e limiar"]
    indice["Índice local vinculado ao catálogo e ao modelo"] --> semantica
    semantica -->|"embedding da pergunta"| ollama["Ollama local"]
    semantica -->|"evidências com similaridade igual ou superior ao limiar"| fichas
    lexical -->|"sem cobertura ou sem evidência no caminho lexical"| abstencao["Abstenção estruturada"]
    semantica -->|"evidência insuficiente ou recuperação indisponível"| abstencao
    fichas -->|"síntese solicitada"| sintese["Até três evidências elegíveis"]
    sintese -->|"pergunta e até três evidências"| ollama
    ollama --> validacao["Validar resposta e referências por afirmação"]
    fichas --> resultado["Resultado estruturado<br/>estado, revisão, evidências e síntese"]
    validacao -->|"síntese informativa ou descarte da síntese"| resultado
    abstencao -->|"estado e revisão do catálogo"| resultado
    recusado -.->|"Catálogo recusado"| metricas["Contador optativo por motivo"]
    abstencao -.->|"Sem cobertura temporal verificada"| metricas
    validacao -.->|"Síntese ou referência inválida"| metricas
```

A invocação `--regulacao` recebe apenas os argumentos da consulta. O resultado
fica na jornada regulatória. A CLI inicia o subprocesso com ambiente mínimo, e
a memória da sessão financeira pertence ao modo `--sessao`.
[Transportes e fronteiras](arquitetura.md#containers-atuais) · [Sessão financeira](agente-financiamento.md#sessão-financeira-interativa)

O [PR #68](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/68) integrou à `main` os controles de catálogo, cobertura e síntese do ADR 0020. O contador da CLI regulatória usa quatro motivos fixos. A cobertura temporal é medida quando a consulta termina em `SEM_COBERTURA_TEMPORAL`. A validação distingue formato ou conteúdo inválido de referência inexistente no contexto ou duplicada. [Motivos de bloqueio e coleta](observabilidade-ia.md#motivos-de-bloqueio)

## Execução

```powershell
.\gradlew.bat :duplicata-escritural-regulacao-mcp:installDist
.\duplicata-escritural-regulacao-mcp\build\install\duplicata-escritural-regulacao-mcp\bin\duplicata-escritural-regulacao-mcp.bat 'agenda online'
.\duplicata-escritural-regulacao-mcp\build\install\duplicata-escritural-regulacao-mcp\bin\duplicata-escritural-regulacao-mcp.bat 'lei art. 3' --em 2019-04-20
```

No Linux, use `./gradlew` e o script em `bin/duplicata-escritural-regulacao-mcp`. Com a distribuição preparada e Java 21 disponível, a busca lexical padrão lê apenas o catálogo local. Use palavras-chave ou um localizador como `resolucao art. 26`. A busca ignora acentos, caixa, pontuação e palavras comuns, exige todos os termos restantes e prioriza coincidências no localizador. Exibe até cinco evidências regulatórias.

Sem data de referência, a CLI encontra ocorrências no catálogo e exibe separadamente a vigência documentada e a cobertura temporal verificada. Com `--em AAAA-MM-DD`, inclui somente evidências regulatórias cujo intervalo verificado cubra a data. A consulta da fonte e o início da vigência documentam fatos distintos da continuidade do texto entre essas datas. A ausência de correspondência e a falta de cobertura temporal têm mensagens distintas. Ambas são resultados válidos (código de saída 0). O código 2 indica argumentos inválidos e o código 3 indica catálogo inválido ou indisponível.

<a name="recuperação-semântica-optativa"></a>

## Busca semântica optativa

A primeira etapa do incremento 2 complementa a busca lexical quando os termos não encontram evidências regulatórias. Os resultados lexicais mantêm sua ordem e a falta de cobertura temporal de uma correspondência lexical mantém a abstenção. Na busca semântica, a data também delimita as evidências regulatórias comparadas. A CLI exibe até três evidências regulatórias com similaridade de cosseno igual ou superior ao limiar informado, com os mesmos localizadores e notas do catálogo.

O caminho optativo usa o Ollama em `127.0.0.1:11434` com `embeddinggemma:300m-qat-q4_0` já instalado. Antes de um ensaio real, confirme a margem de RAM e execute o Ollama com `OLLAMA_NO_CLOUD=1`. A CLI consulta a identidade do modelo e solicita o descarregamento após cada lote de embeddings em CPU. [Configuração local do Ollama](https://docs.ollama.com/faq#how-do-i-disable-ollamas-cloud-features) · [Modelo](https://ollama.com/library/embeddinggemma:300m-qat-q4_0)

```powershell
$cli = '.\duplicata-escritural-regulacao-mcp\build\install\duplicata-escritural-regulacao-mcp\bin\duplicata-escritural-regulacao-mcp.bat'
$indice = '.gradle\consulta-regulatoria'
New-Item -ItemType Directory -Force $indice | Out-Null
& $cli --indexar $indice
$limiar = Read-Host 'Limiar calibrado para este catálogo e modelo (ponto decimal)'
& $cli 'Pedi os dados da carteira. Onde vejo o retorno?' --indice $indice --limiar $limiar
```

Ambos os comandos aceitam `--catalogo DIRETÓRIO --catalogo-sha256 DIGEST_APROVADO`. O índice JSON é um arquivo local gerado, com versão de formato, SHA-256 do catálogo, nome e digest do modelo e um vetor por evidência regulatória. Reconstrua-o ao mudar o catálogo ou o modelo. Uma reconstrução incompleta preserva o índice anterior. O código 4 indica falha na indexação. Se o índice estiver incompatível ou o serviço falhar, a consulta informa a indisponibilidade da busca semântica e preserva a abstenção.

O limiar é obrigatório para a busca semântica, entre zero exclusivo e um inclusivo. A calibração deve usar perguntas pertinentes e fora do recorte para a combinação de catálogo e digest selecionada. Reserve consultas independentes para a avaliação. Similaridade indica proximidade textual e pode trazer evidências regulatórias irrelevantes. O aceite requer manter os acertos por artigo e termo, encontrar a evidência esperada entre os três primeiros resultados em pelo menos três das quatro paráfrases acordadas e abster-se nos controles de assunto e data. A qualidade em português, a calibração e as medições de RAM e latência continuam pendentes com o modelo real.

| Casos de avaliação | Consultas e referências esperadas |
|---|---|
| Busca direta | `resolucao art. 26`, `agenda online` e `opt-out financiador` devem preservar as evidências regulatórias da busca lexical. |
| Paráfrases | Quem permite que participantes vejam a carteira de recebíveis? (Resolução BCB nº 339, art. 26.) Como retirar a permissão de acesso à carteira? (Convenção ou Manual de Operações da B3, Opt-out.) Onde vejo o retorno quando a solicitação de dados da carteira terminar? (Manual de Operações da B3, Agenda Online.) Em que ambiente se cria a duplicata digital? (Lei nº 13.775, art. 3º.) |
| Abstenção | Pergunta sobre alíquota do imposto de importação e `resolucao art. 26 --em 2020-01-01`. |

## Síntese contextualizada optativa

Acrescente `--sintetizar` à consulta lexical ou semântica. Por exemplo, `& $cli 'opt-in pelo financiador' --sintetizar`. A CLI envia a pergunta e até três evidências regulatórias já recuperadas, dentro de um limite de 3.000 bytes para os dados do contexto. Cada evidência regulatória inclui a vigência documentada e a cobertura temporal verificada em campos distintos. Datas vazias indicam informação desconhecida. O modelo recebe instrução para se abster quando a pergunta exigir uma afirmação de vigência sem cobertura verificada. A CLI valida os tipos JSON do texto e dos IDs antes de convertê-los e resolve as referências pelos registros do catálogo.

A execução usa `qwen2.5:1.5b` em CPU no mesmo Ollama local, com a nuvem desabilitada no servidor e modelo previamente instalado. Recuperação e síntese compartilham 30 s desde o início da consulta. Antes da síntese, a CLI verifica que nenhum outro modelo permanece residente. O chat recebe uma única chamada, sem ferramentas, credenciais, proxy ou redirecionamento. Uma resposta inválida, uma falha ou o fim do prazo preservam a exibição das evidências regulatórias. Quando a busca se abstém, a CLI dispensa a síntese. [Chat local e respostas estruturadas](https://docs.ollama.com/api/chat) · [Modo exclusivamente local](https://docs.ollama.com/faq#how-do-i-disable-ollamas-cloud-features)

A validação confirma que cada ID pertence às evidências regulatórias enviadas ao modelo. O suporte de cada afirmação pelo texto da evidência regulatória ainda precisa ser avaliado na demonstração com o modelo real, junto com RAM, latência e comportamento de abstenção em português. Para esse ensaio, os limites iniciais propostos são 2.048 MiB disponíveis antes de cada etapa e 512 MiB de margem durante a execução.

## Ensaio operacional optativo

Após cumprir o [roteiro do ADR 0018](adr/0018-ai-evals-reproduziveis.md#roteiro-optativo-do-incremento-3), defina `TESTE_OLLAMA_LOCAL=1` e execute a síntese do dataset fictício fora da CI.

```powershell
.\gradlew.bat --offline :duplicata-escritural-regulacao-mcp:test --tests '*EnsaioRegulatorioOllamaTests.avaliaSinteseEAbstencaoDoDatasetExistente' --rerun
```

Para a busca semântica, defina também `TESTE_EMBEDDING_LOCAL=1` em estação que já tenha o EmbeddingGemma instalado.

```powershell
.\gradlew.bat --offline :duplicata-escritural-regulacao-mcp:test --tests '*EnsaioRegulatorioOllamaTests.calibraEReavaliaRecuperacaoComCatalogoVersionado' --rerun
```

O relatório JUnit registra duração, RAM, revisão do catálogo, digest do modelo de embeddings, limiar e as afirmações com as evidências regulatórias citadas no caso combinado. Confira o suporte factual de cada afirmação na nota correspondente. A CI exclui toda a tag `modelo-real`.

A validação da síntese é integral. Um envelope incompatível ou uma referência inválida descarta todas as afirmações, mantendo as evidências regulatórias recuperadas. A data explícita restringe as evidências enviadas ao modelo à cobertura verificada. Os IDs únicos por afirmação identificam essas evidências, com URLs e localizadores resolvidos no catálogo. A avaliação do suporte factual e de alegações temporais na prosa exige conferência nas fontes. [ADR 0020](adr/0020-seguranca-e-guardrails-de-ia.md#incremento-3--catálogo-e-síntese-regulatória)

## Servidor MCP stdio

Após `installDist`, configure um cliente MCP local para iniciar o executável instalado com `--mcp`. Use o script `bin/duplicata-escritural-regulacao-mcp` no Linux ou o `.bat` pela execução de comandos do Windows. O cliente negocia a revisão `2025-11-25` e encontra `consultar_regulacao` em `tools/list`. O subprocesso usa stdin e stdout para mensagens MCP e stderr para diagnósticos. Fechar stdin encerra o processo. [Transporte MCP stdio](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports#stdio)

A ferramenta aceita `pergunta`, `dataReferencia` opcional no formato `AAAA-MM-DD` e `sintetizar` opcional, com padrão `false`. O cliente recebe `structuredContent` com o SHA-256 do catálogo, evidências regulatórias no campo `fichas`, estado da recuperação e estado da síntese. As evidências regulatórias trazem a edição, a URL oficial, o localizador, os hashes e os períodos de vigência e de cobertura. Cada afirmação cita IDs dessas evidências regulatórias. A ausência de evidência ou cobertura é um resultado estruturado. Uma falha na síntese mantém as evidências regulatórias. [Resultados estruturados MCP](https://modelcontextprotocol.io/specification/2025-11-25/server/tools#structured-content)

O usuário pode configurar `--catalogo DIRETÓRIO --catalogo-sha256 DIGEST_APROVADO` e `--indice DIRETÓRIO --limiar N` na inicialização. A chamada MCP fica restrita aos argumentos do schema. O catálogo é validado ao iniciar e permanece fixo até o próximo processo. A busca mantém o orçamento compartilhado de 30 s com a síntese e o servidor admite uma consulta por vez. O [modo regulatório do agente](agente-financiamento.md#consulta-regulatória) inicia esse subprocesso sob demanda.

## Fontes e redistribuição

| Fonte | Edição e localizadores |
|---|---|
| Lei nº 13.775/2018 | Publicação original de 21/12/2018, arts. 3º e 13. O início registrado aplica a vacância do art. 13 pela contagem do art. 8º, § 1º, da LC nº 95/1998. [Câmara dos Deputados](https://www2.camara.leg.br/legin/fed/lei/2018/lei-13775-20-dezembro-2018-787500-publicacaooriginal-157047-pl.html) · [LC nº 95/1998](https://www.planalto.gov.br/ccivil_03/leis/lcp/lcp95.htm#art8) |
| Resolução BCB nº 339/2023 | Versão 6 do texto consolidado, atualizada em 18/12/2026, art. 26, III e § 3º, e art. 30, § 1º, III. [Banco Central](https://www.bcb.gov.br/estabilidadefinanceira/exibenormativo?numero=339&tipo=Resolu%C3%A7%C3%A3o%20BCB) |
| Convenção de Duplicatas Escriturais | Edição de 29/11/2024, Anexo I, §§ 13.1–13.5. [PDF oficial](https://www.bcb.gov.br/content/estabilidadefinanceira/spb_docs/convencoes/Conven%C3%A7%C3%A3o%20entre%20Entidades%20Registradoras%2C%20Deposit%C3%A1rios%20Centrais%20e%20Escrituradores%20-%20Duplicatas%20Escriturais.pdf#page=271) |
| Manuais públicos da B3 | Manual de Normas de 30/06/2026, arts. 39–40, e Manual de Operações V5.1 de 03/08/2026, §§ 8.1.1, 8.1.4–8.1.6 e 8.2.1–8.2.2. Os localizadores distinguem páginas impressas e posição no PDF quando diferem. [Manual de Normas](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf#page=27) · [Manual de Operações](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=50) |

O art. 8º, IV, da Lei nº 9.610/1998 exclui os textos de leis, regulamentos e demais atos oficiais da proteção autoral. A exceção foi considerada para o texto legal e o normativo. Os termos de uso da B3 restringem a utilização do material do site e a publicação pública da Convenção no portal do BCB não demonstrou licença de redistribuição. O repositório e a distribuição contêm apenas evidências regulatórias autorais e referências. [Lei nº 9.610/1998](https://www2.camara.leg.br/legin/fed/lei/1998/lei-9610-19-fevereiro-1998-365399-normaatualizada-pl.html) · [Termos de uso da B3](https://www.b3.com.br/pt_br/termos-de-uso-e-protecao-de-dados/termos-de-uso/)

## Revisão do catálogo

O [TSV](../duplicata-escritural-regulacao-mcp/src/main/resources/br/com/duplicataescritural/regulacao/catalogo.tsv) usa UTF-8 e LF, com um registro por evidência regulatória. `sha256Fonte` refere-se aos bytes da fonte oficial consultada, sem o fragmento de página. O hash corresponde ao HTML da publicação da Lei no portal da Câmara, ao JSON que fornece o texto consolidado da Resolução BCB nº 339 e ao PDF dos manuais e da Convenção. O valor `-` designa hash de origem indisponível, início de vigência desconhecido ou fim de vigência sem registro, conforme a coluna. [JSON oficial da Resolução BCB nº 339](https://www.bcb.gov.br/api/conteudo/app/normativos/exibenormativo?p1=Resolu%C3%A7%C3%A3o%20BCB&p2=339)

1. Consulte fontes oficiais e confira edição, localizador e vigência de cada evidência regulatória. Preencha `coberturaDesde` e `coberturaAte` com as datas inclusivas que a curadoria verificou, limitadas à vigência documentada quando conhecida e à data de consulta. Repita a data para cobertura de um único dia ou use `-` nos dois campos se a cobertura for desconhecida. Guarde os originais fora do Git e calcule o hash sobre os bytes recebidos, quando disponíveis. Use um novo ID se preservar uma edição anterior junto da nova.
2. Prepare `catalogo.tsv` no diretório candidato. O manifesto local `catalogo.sha256` pode acompanhar a edição como material de revisão. Após revisar os dados, registre o digest SHA-256 hexadecimal minúsculo aprovado em configuração controlada separadamente. Obtenha o valor desse registro ao ativar a edição.
3. Consulte o candidato com `--catalogo DIRETÓRIO --catalogo-sha256 DIGEST_APROVADO`. A CLI compara o digest aprovado com os bytes carregados e recusa toda a revisão se a integridade ou a estrutura falhar. O código 2 indica ausência de um dos parâmetros e o código 3 indica catálogo inválido ou indisponível. Para retornar à edição empacotada, omita ambos. Para usar outra edição aprovada, forneça seu diretório e seu digest registrado.
