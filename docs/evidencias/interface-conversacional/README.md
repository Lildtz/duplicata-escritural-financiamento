# Jornada web do Agente de Financiamento

As telas foram produzidas pelo Agente web e pelos formulários reais do incremento 1. A interface identifica o **modelo de IA simulado**. O navegador acessa o Agente por HTTPS, o cliente MCP usa outro servidor HTTPS e o Banco DUP calcula em Java. A fixture simula as leituras RDE, com dados fictícios. [ADR 0025](../../adr/0025-interface-conversacional-do-agente-financiamento.md)

| Evidência | Asserção |
| --- | --- |
| [Conversa](conversa.png) | O operador autenticado informa o objetivo, a Agenda, as Duplicatas e as condições da consulta. |
| [Revisão da simulação](revisao-simulacao.png) | A operação e as premissas aparecem antes da confirmação. |
| [Simulação](simulacao.png) | O líquido estimado de R$ 282,16 coincide com a execução equivalente da CLI e a tela informa a data da fotografia. |
| [Revisão do planejamento](revisao-planejamento.png) | A tela apresenta meta de R$ 380,00, teto por Sacado de 60% e prazo máximo de 30 dias corridos. |
| [Planejamento](planejamento.png) | O Banco DUP encontra uma composição de três Duplicatas com líquido estimado de R$ 387,50. |
| [Esclarecimento](esclarecimento.png) | Pedido incompleto recebe orientação para reformular e fica sem opção de confirmar. |
| [Cancelamento](cancelamento.png) | Cancelar descarta a proposta e permite iniciar outro pedido. |
| [Agenda indisponível](bloqueio.png) | O Banco DUP recusa uma referência fora do vínculo. A tela apresenta mensagem sanitizada, sem composição ou valor estimado. |
| [Bloqueios no Grafana](grafana.png) | A consulta do painel retorna uma abstenção e um cancelamento no snapshot da jornada web. |

O navegador verifica o conteúdo visível e o ajuste horizontal a 390 px na conversa e na revisão. A fixture confere as leituras RDE das duas consultas autorizadas antes de exportar as imagens. A verificação HTTPS complementar cobre duas confirmações concorrentes, isolamento entre sessões, CSRF, origem divergente, cancelamento e logout.

## Reprodução

Use Java 21, Node.js 24 e Chrome. A execução de referência usou Java 21.0.12.1, Node.js 24.19.0 e Chrome 159.0.8154.113. O Wrapper usa o cache Gradle local. O Chrome roda com perfil temporário e confiança restrita à impressão da chave TLS efêmera do Agente. Os serviços e as credenciais efêmeras são criados pelo teste.

```powershell
$env:CI = 'true'
$env:CONVERSA_CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
$env:CONVERSA_EVIDENCIAS_DIR = Join-Path (Get-Location) 'build/adr-0025-evidencias'
.\gradlew.bat --offline --console=plain --max-workers=2 :duplicata-escritural-financiamento-api:test --rerun --tests '*TransporteMcpHttpTests.evidenciaConversaWeb' --tests '*TransporteMcpHttpTests.conversaWebHttpsIsolaSessaoEConsomeUmaVez'
```

O teste [TransporteMcpHttpTests](../../../duplicata-escritural-financiamento-api/src/test/java/br/com/duplicataescritural/financiamento/mcp/TransporteMcpHttpTests.java) usa o [roteiro de captura](capturar.mjs). Ele exporta os PNGs de 1440 × 1000 e `snapshot.openmetrics` para `CONVERSA_EVIDENCIAS_DIR`. A candidata é a árvore de trabalho do ADR 0025 sobre `06b962d93e55d5810e5c912b200ab8386b9ffaea`.

Para reproduzir o painel, importe o snapshot conforme o [roteiro de replay em contêineres descartáveis](../guardrails/README.md#reprodução). Use uma janela UTC de 60 segundos terminando no timestamp da amostra e abra o painel **Bloqueios por motivo** (ID 27). A captura de referência usou Grafana 13.3.1 e Prometheus 3.13.5, com a janela terminando em 31/12/2026 às 01:33:49.729 UTC. O datasource do Grafana e o Prometheus devolveram `abstencao=1` e `confirmacao_cancelada=1` para `sum by (jornada, motivo) (ia_guardrails_bloqueios_total)`.
