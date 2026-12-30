# Registro de intenção de financiamento

As imagens mostram a interface HTTPS do Banco DUP em uma execução do incremento 2 do ADR 0024 sobre `f8a3d6bb246c4b450b6e51eed6ee9e70b16cb239`. O operador avalia duas Duplicatas fictícias, de R$ 12.000,00 e R$ 8.000,00, com meta de R$ 18.500,00. A simulação estima R$ 19.745,08 líquidos no cenário de 15 dias. Os identificadores e horários variam com a execução.

| Captura | Asserções na mesma execução |
| --- | --- |
| [Preparação](preparacao.png) | Sessão autenticada em HTTPS e formulário com a Agenda provisionada. O navegador também verifica a largura do conteúdo em 390 px. |
| [Revisão da composição](revisao.png) | A página informa o líquido esperado e duas Duplicatas. O navegador confere o botão **Registrar interesse no financiamento** e o aviso sobre o alcance do registro. O PostgreSQL do Banco DUP contém uma revisão e zero intenções registradas. |
| [Registro confirmado](confirmada.png) | A tela mostra **Interesse no financiamento registrado**. O navegador verifica que o protocolo corresponde à revisão exibida. O PostgreSQL contém uma intenção registrada. |
| [Repetição idempotente](duplicidade.png) | A nova submissão do mesmo formulário recebe o mesmo protocolo e horário. O PostgreSQL continua com uma intenção registrada e o contador de leituras RDE fica inalterado. |
| [Recuperação após novo login](recuperacao.png) | O navegador encerra a sessão, autentica novamente o mesmo operador e consulta pela Agenda e pela referência exibida antes da confirmação. A resposta contém o protocolo e o horário da execução, sem novas leituras RDE ou novos registros. |
| [Bloqueio após Opt-out](bloqueio.png) | A segunda revisão foi preparada com Opt-in ativo. A Signatária conclui o Opt-out antes do clique final. O navegador verifica o bloqueio sem protocolo ou composição e o PostgreSQL continua com apenas a primeira intenção registrada. |

As seis capturas vieram da interface real. Na preparação, o operador informa a Agenda e as Duplicatas. Na revisão, confere a estimativa e guarda a referência. A confirmação emite um protocolo, a repetição devolve o mesmo protocolo e a recuperação permite consultá-lo após novo login. Se a Signatária revogar a autorização antes da confirmação, a tela informa que a Agenda está indisponível. O registro expressa interesse em análise posterior, sem contratação, aprovação de crédito, reserva de Duplicatas ou liberação de recursos.

As imagens estão integradas à `main` pelo [PR #76](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/76). [Proposta de atualização da Wiki](proposta-wiki.md)

## Reprodução

Use Java 21, Docker, Node.js 24 e Chrome. A execução de referência usou Java 21.0.12.1, Node.js 24.19.0 e Chrome 159.0.8154.113. O Wrapper usa as dependências Gradle em cache. O teste inicia a API e o Worker reais da Signatária, dois PostgreSQL descartáveis e o Banco DUP. O navegador usa o certificado efêmero da fixture com exceção de confiança restrita à impressão da chave da fixture. O cliente Java valida esse certificado em seu próprio truststore. O roteiro dispensa provedores de IA. [Comportamento da exceção SPKI no Chromium](https://codereview.chromium.org/2753123002)

```powershell
$env:CI = 'true'
$env:INTENCAO_CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
$env:INTENCAO_EVIDENCIAS_DIR = Join-Path (Get-Location) ('build/adr-0024-inc2-' + [guid]::NewGuid())
.\gradlew.bat --offline --console=plain --max-workers=2 :duplicata-escritural-financiamento-api:test --rerun --tests '*RegistroIntencaoVerticalTests'
if ($LASTEXITCODE -ne 0) { throw 'A fixture vertical falhou.' }
```

O teste [RegistroIntencaoVerticalTests](../../../duplicata-escritural-financiamento-api/src/test/java/br/com/duplicataescritural/financiamento/consultarecebiveis/integracao/RegistroIntencaoVerticalTests.java) aciona [capturar.mjs](capturar.mjs) com o Chrome em perfil temporário. Os PNGs de 1440 × 900 são copiados para o diretório de saída depois das asserções do navegador, das contagens no PostgreSQL e da conclusão do Opt-out na Signatária. A rodada de nomenclatura atualizou revisão, confirmação e duplicidade. Preparação, recuperação e bloqueio mantiveram as imagens anteriores. Por isso, o protocolo da captura de recuperação difere do da captura de confirmação. A fixture compara protocolo e instante dentro da mesma execução.

Para repetir a validação vertical por cliente Java, remova `INTENCAO_EVIDENCIAS_DIR` e execute o mesmo teste. A recuperação retorna `404` para revisão pendente, alheia ou inexistente e `403` para POST sem CSRF. Após nova autenticação, a leitura do protocolo preserva o número de registros e de chamadas RDE. A variante também verifica adulteração, cancelamento e o HTTP 404 após Opt-out.

[ADR 0024](../../adr/0024-registro-de-intencao-de-financiamento.md) · [Ativação local](../../../infra/local/README.md#registro-de-intenção-de-financiamento)
