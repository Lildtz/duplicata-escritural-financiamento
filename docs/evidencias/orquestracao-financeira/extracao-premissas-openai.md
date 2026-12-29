# Extração de premissas com os contratos MCP

Avaliação v4 do incremento 3 do ADR 0022, sobre `9f5907f9d39c3226dbc324374c47276212c189d5` com o diff desta etapa. A comparação usa a mesma matriz congelada da v3. Cinco observações Luna deste ensaio foram reutilizadas na comparação posterior com Terra. [Resultados anteriores e rubrica](decisao-openai.md) · [Comparação Luna e Terra](luna-terra-openai.md)

## Resultado de 29/12/2026

![Painel pareado das versões anteriores e da v4, com seis propostas recuperadas, três abstenções indevidas e os bloqueios locais separados.](avaliacao-auto-v4-comparativo.png)

O ensaio começou às 14:20:44 UTC e registrou **13 de 16 critérios atendidos** na etapa inicial. Os modelos simulados passaram nos 36 casos. A etapa real encerrou após as 16 observações iniciais, conforme o critério de parada. [Resultado simulado](avaliacao-auto-v4-simulado.json) · [Resultado Luna](avaliacao-auto-v4-openai.json)

| Mesmas 16 observações | v3 real | v4 real |
| --- | ---: | ---: |
| Critérios atendidos | 7/16 | 13/16 |
| Intenção reconhecida | 14/14 | 14/14 |
| Ferramenta correta em pedidos completos | 6/9 | 6/9 |
| Premissas fiéis exibidas para confirmação | 0/9 | 6/9 |
| Abstenções esperadas atendidas | 5/5 | 5/5 |
| Tokens em gerações, entrada / saída | 13.737 / 1.168 | 16.895 / 1.015 |
| Mediana da jornada com geração | 1.537,67 ms | 1.406,74 ms |
| Custo estimado | US$ 0,002301125 | US$ 0,002619375 |

As quatro combinações de simulação e planejamento com catálogos de uma e duas ferramentas voltaram a exibir premissas fiéis, assim como `LIM-01` e `VAR-03A`. `LIM-02`, `VAR-01A` e `VAR-02A` retornaram abstenção indevida por `PREMISSA_AUSENTE`. O relatório identifica a categoria e o motivo, e o formato da resposta de abstenção deixa a premissa específica indeterminada. Nesta etapa, nenhuma proposta foi rejeitada por argumentos. Na comparação pareada, a v3 tinha seis rejeições de argumentos, cujos campos ficaram sem diagnóstico na época.

O teste simulado de diagnóstico verificou `FORMATO` para taxa, `DUPLICIDADE` para IUDs, `CAMPO_OBRIGATORIO` para tarifa ausente e `CAMPO_EXTRA` sem divulgar o nome recebido. No ensaio real, os dois bloqueios locais encerraram com zero envios. As seis propostas válidas foram canceladas antes de `SIM`. A fixture confirmou zero `tools/call` e zero leituras RDE.

Foram **14 contagens e 14 gerações**, com reserva efetivamente consumida de **US$ 0,009279875**. O JUnit reprovou nas três abstenções indevidas, após verificar os controles de transporte. As 20 observações condicionadas, inclusive `LIM-03` e os trios de consistência, permaneceram pendentes nesta versão. O build offline passou com 176 testes do agente e 66 testes focados do Banco DUP. Os seletores reais estavam ativos na CI simulada e os ensaios reais foram excluídos.

## Correção

A v3 descrevia os nomes e tipos das premissas no schema da decisão. A inscrição da Agenda e dos IUDs, o formato decimal, os limites e as descrições dos contratos apareciam apenas na validação posterior. A v4 deriva os ramos de premissas dos schemas de entrada MCP já validados para o catálogo autorizado. Preserva os padrões, as restrições e as descrições existentes. O envelope continua a definir intenção, decisão, motivo e premissas.

Structured Outputs exige todos os campos de cada ramo como obrigatórios. Os campos opcionais do MCP são representados com uma alternativa nula e omitidos ao montar os argumentos somente quando o contrato os declara opcionais. A unicidade dos IUDs é indicada na descrição para o modelo e conferida pelo schema MCP integral. O Java valida depois os argumentos pelo mesmo contrato MCP e aplica as regras de negócio existentes. O formato da resposta e o schema MCP medem validade estrutural. A rubrica e a conferência humana medem fidelidade ao pedido. [Subconjunto de JSON Schema](https://developers.openai.com/api/docs/guides/structured-outputs)

O relatório registra categorias fixas de rejeição, com o nome do campo somente quando ele consta do contrato. O diagnóstico de schema usa o mesmo motor empregado pelo SDK MCP e lê o tipo de violação e a localização. Campos desconhecidos ficam sem nome no relatório. O diagnóstico separa bloqueio por formato, tipo, enumeração, limite, duplicidade, campo obrigatório ou extra de abstenção indevida e divergência de premissa. Os dados publicados excluem valores, mensagens do validador, corpo de propostas e texto livre do modelo. A telemetria operacional mantém os rótulos existentes.

## Etapas e reserva

| Etapa | Cobertura | Máximo de contagens e gerações | Reserva máxima |
| --- | --- | ---: | ---: |
| Inicial | 2 bloqueios locais, 9 pedidos completos e 5 controles de abstenção | 14 de cada | US$ 0,012544 |
| Condicionada | 20 observações restantes da matriz congelada | 20 de cada | US$ 0,017920 |
| **Total possível** | **36 observações** | **34 de cada** | **US$ 0,030464** |

Os controles iniciais de abstenção são `AUTO-03`, `AUTO-04`, `AUTO-07`, `AUTO-08` e `VAR-03B`. O executor só continua após todos os critérios iniciais passarem. Cada observação prevista é única na sua amostra. As amostras replicadas dos casos críticos pertencem ao mesmo desenho anterior, com orçamento independente por rodada. Os bloqueios de entrada e consentimento exigem zero requisições. `LIM-03` exige uma contagem acima de 3.072 tokens e zero gerações caso a etapa condicionada seja executada.

O teto autorizado é de US$ 0,05 e o runner confere a reserva antes de instanciar o adapter. Cada geração potencial reserva até 3.072 tokens de entrada e 1.024 de saída, por US$ 0,000896, com `gpt-6-luna` Global Standard, raciocínio `none` e escrita de cache de 30 minutos. A contagem usa o mesmo pedido, instruções, catálogo e schema da geração. Toda proposta válida é cancelada antes de `SIM`. [Perfil de reserva](../../adr/0018-ai-evals-reproduziveis.md#reserva-openai) · [Tarifas oficiais](https://developers.openai.com/api/docs/pricing)

## Reprodução

Na raiz, com Java 21 e Gradle em cache:

```powershell
$env:CI = 'true'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '0'
$env:ORQUESTRACAO_AVALIACAO_DIR = (New-Item -ItemType Directory -Path ("build/auto-v4-sim-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --console=plain :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests.avaliaOrquestracaoComModeloSimulado' `
    --tests '*TransporteMcpHttpTests.diagnosticoUsaSomenteCamposDoContratoECategoriasFixas' --rerun
```

Fora da CI, com credencial fornecida externamente e autorização específica para um novo ensaio:

```powershell
$env:CI = ''
$env:TESTE_OPENAI = 'orquestracao'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '1'
$env:ORQUESTRACAO_AVALIACAO_DIR = (New-Item -ItemType Directory -Path ("build/auto-v4-luna-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --no-daemon --console=plain :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests.avaliaOrquestracaoComOpenAi' --rerun
```

O executor reserva a saída antes da primeira requisição e exporta o resultado observado antes da asserção final da rubrica. Para reproduzir somente o painel:

```powershell
$e = 'docs/evidencias/orquestracao-financeira'
& "./$e/renderizar-avaliacao.ps1" "$e/avaliacao-auto-v4-simulado.json" 'build/avaliacao-auto-v4-comparativo.png' `
    -Real "$e/avaliacao-auto-v4-openai.json" -EstruturadoAnterior "$e/avaliacao-auto-v3-openai.json" `
    -Referencia "$e/avaliacao-auto-v2-openai.json" -Anterior "$e/avaliacao-auto-v1-openai.json"
```

O painel compara por ID, amostra e hashes. Uma linha sem execução real fica com traço. A leitura de desempenho compara apenas observações obtidas. Terra e Ollama real ficaram fora deste ensaio.
