# Do planejamento ao registro de interesse

O navegador percorre duas origens HTTPS locais, com contas e sessões distintas. O modelo de interpretação é **simulado** e usa dados fictícios. O Banco DUP calcula as estimativas em Java e consulta a API e o Worker reais da Signatária da fixture.

| Captura | O que a fixture verifica |
| --- | --- |
| [Pedido e revisão no Agente](pedido-conversacional.png) | O operador recebe a proposta de planejamento e revisa as premissas. A navegação só aparece depois da confirmação da consulta. |
| [Meta atingida](planejamento-conversacional.png) | O líquido estimado de R$ 19.745,08 atinge a meta de R$ 18.500,00 no recorte e a interface oferece o link fixo para o Banco DUP. O planejamento deixa zero revisões e zero intenções no PostgreSQL do Banco DUP. |
| [Login independente do Banco DUP](login-banco.png) | O link abre `/intencoes` e a sessão do Agente deixa o operador na tela de login do banco. A navegação chega sem parâmetros, fragmento ou Referer, e sem nova leitura RDE. |
| [Preparação](preparacao.png) e [revisão](revisao.png) | Após autenticar no Banco DUP, o operador informa as premissas e revisa a composição calculada ali. A revisão ainda deixa zero intenções registradas. |
| [Interesse registrado](confirmada.png) | O operador confirma a revisão no Banco DUP e recebe o protocolo da mesma revisão. O PostgreSQL contém uma intenção registrada. |
| [Repetição](duplicidade.png) e [recuperação](recuperacao.png) | A repetição devolve o mesmo protocolo e instante. A recuperação após novo login também devolve o registro original. As duas ações preservam o total de registros e de leituras RDE. |
| [Segunda revisão](revisao-antes-opt-out.png) e [bloqueio após Opt-out](bloqueio.png) | O fluxo começa novamente pelo Agente. A Signatária conclui o Opt-out entre a revisão no Banco DUP e o clique final. A revalidação bloqueia o registro sem protocolo e o PostgreSQL conserva somente a primeira intenção. |

## Reprodução

Use Java 21, Node.js 24, Chrome e Docker com a imagem `postgres:18-alpine` disponível. A fixture usa dois PostgreSQL descartáveis, inicializa a API e o Worker reais da Signatária e inicia o Banco DUP e o Agente em portas distintas. O Chrome em perfil temporário confia apenas nos certificados efêmeros da fixture para as duas origens.

```powershell
$env:CI = 'true'
$env:INTENCAO_CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
$env:CONVERSA_REGISTRO_EVIDENCIAS_DIR = Join-Path (Get-Location) ('build/adr-0025-inc3-' + [guid]::NewGuid())
.\gradlew.bat --offline --console=plain --max-workers=2 :duplicata-escritural-financiamento-api:test --rerun --tests '*RegistroIntencaoVerticalTests'
if ($LASTEXITCODE -ne 0) { throw 'A fixture vertical falhou.' }
```

O [teste vertical](../../../../duplicata-escritural-financiamento-api/src/test/java/br/com/duplicataescritural/financiamento/consultarecebiveis/integracao/RegistroIntencaoVerticalTests.java) executa o [roteiro Chrome](../../registro-intencao-financiamento/capturar.mjs) e exporta as imagens de 1440 × 1100 após validar o navegador, as leituras RDE e o conteúdo no PostgreSQL. O [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78) integrou as capturas no merge `313c4e504ff602e4a6e34ef6e909524a0ed2987d`. A execução de referência corresponde ao incremento 3 sobre `0fa12e0c2161bb83edc24f3db4a4cb543cd33afe`. IUDs, referências e instantes de protocolo variam por execução.

[ADR 0025](../../../adr/0025-interface-conversacional-do-agente-financiamento.md) · [ADR 0024](../../../adr/0024-registro-de-intencao-de-financiamento.md)
