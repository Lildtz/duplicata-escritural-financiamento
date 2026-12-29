param(
    [Parameter(Mandatory = $true)][string]$Entrada,
    [Parameter(Mandatory = $true)][string]$Saida,
    [string]$Real,
    [string]$Anterior,
    [string]$Referencia,
    [string]$EstruturadoAnterior,
    [string]$Terra,
    [string]$ComplementoTerra
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$json = (Get-Content -LiteralPath $Entrada -Encoding UTF8 -Raw).Replace("`r`n", "`n")
$relatorio = $json | ConvertFrom-Json
if ($Terra -and !$ComplementoTerra) {
    if ($relatorio.dataset -ne 'avaliacao-auto-v4' -or $relatorio.origem -ne 'openai' -or $relatorio.modelo -ne 'gpt-6-luna') {
        throw 'O comparativo entre modelos deve partir do relatório Luna real da v4.'
    }
} elseif ($relatorio.dataset -notin @('avaliacao-auto-v1', 'avaliacao-auto-v2', 'avaliacao-auto-v3', 'avaliacao-auto-v4') -or
          $relatorio.origem -notin @('simulado', 'ollama')) {
    throw 'Relatório incompatível com a avaliação da seleção automática.'
}
$cultura = [Globalization.CultureInfo]::GetCultureInfo('pt-BR')
$altura = if ($ComplementoTerra) { 1230 } elseif ($Terra) { 954 } else {
    switch ($relatorio.dataset) { 'avaliacao-auto-v4' { 1650 } 'avaliacao-auto-v3' { 1490 } default { 1240 } }
}
$imagem = [Drawing.Bitmap]::new(1440, $altura)
$grafico = [Drawing.Graphics]::FromImage($imagem)
$grafico.TextRenderingHint = [Drawing.Text.TextRenderingHint]::AntiAliasGridFit

function Cor($hex) { [Drawing.ColorTranslator]::FromHtml($hex) }
function Fundo($x, $y, $largura, $altura, $cor) {
    $pincel = [Drawing.SolidBrush]::new((Cor $cor))
    try { $grafico.FillRectangle($pincel, $x, $y, $largura, $altura) } finally { $pincel.Dispose() }
}
function Texto($valor, $x, $y, $tamanho = 17, $cor = '#172c36', [switch]$Negrito) {
    $estilo = if ($Negrito) { [Drawing.FontStyle]::Bold } else { [Drawing.FontStyle]::Regular }
    $fonte = [Drawing.Font]::new('Segoe UI', $tamanho, $estilo, [Drawing.GraphicsUnit]::Pixel)
    $pincel = [Drawing.SolidBrush]::new((Cor $cor))
    try { $grafico.DrawString([string]$valor, $fonte, $pincel, $x, $y) } finally {
        $fonte.Dispose()
        $pincel.Dispose()
    }
}
function Placar($campo) {
    $aplicaveis = @($relatorio.casos | Where-Object { $null -ne $_.$campo })
    $atendidos = @($aplicaveis | Where-Object { $_.$campo }).Count
    "$atendidos/$($aplicaveis.Count)"
}
function Resultado($valor, $x, $y) {
    if ($null -eq $valor) { Texto '—' $x $y 16 '#526971' }
    elseif ($valor) { Texto 'Atendido' $x $y 16 '#18624d' -Negrito }
    else { Texto 'Divergiu' $x $y 16 '#963c28' -Negrito }
}
function Milissegundos($micros) {
    if ($null -eq $micros) { return '—' }
    ($micros / 1000).ToString('0.00', $cultura)
}
function HashRelatorio($conteudo) {
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        [BitConverter]::ToString($sha256.ComputeHash([Text.Encoding]::UTF8.GetBytes($conteudo))).Replace('-', '').ToLowerInvariant()
    } finally { $sha256.Dispose() }
}
function Dolares($nanodolares) {
    if ($null -eq $nanodolares) { return '—' }
    'US$ ' + ([decimal]$nanodolares / 1000000000).ToString('0.000000000', $cultura)
}

function ConsolidarTerra($jsonLuna, $jsonRecorte, $jsonComplemento) {
    $luna = $jsonLuna | ConvertFrom-Json
    $recorte = $jsonRecorte | ConvertFrom-Json
    $complemento = $jsonComplemento | ConvertFrom-Json
    if ($relatorio.origem -ne 'simulado' -or $relatorio.dataset -ne 'avaliacao-auto-v4' -or
            $luna.modelo -ne 'gpt-6-luna' -or $recorte.modelo -ne 'gpt-6.1-terra' -or $complemento.modelo -ne $recorte.modelo -or
            $recorte.casos.Count -ne 5 -or $complemento.casos.Count -ne 31 -or
            $complemento.recorteReutilizadoSha256 -ne (HashRelatorio $jsonRecorte)) {
        throw 'Relatórios incompatíveis com a consolidação Terra.'
    }
    foreach ($r in @($luna, $recorte, $complemento)) {
        if ($r.origem -ne 'openai' -or $r.dataset -ne $relatorio.dataset -or $r.variacoesSha256 -ne $relatorio.variacoesSha256) {
            throw 'A versão, a origem e as variações da matriz precisam coincidir.'
        }
    }
    $terra = @($recorte.casos) + @($complemento.casos)
    $paresLuna = foreach ($s in $relatorio.casos) {
        $t = @($terra | Where-Object { $_.id -eq $s.id -and $_.amostra -eq $s.amostra })
        $l = @($luna.casos | Where-Object { $_.id -eq $s.id -and $_.amostra -eq $s.amostra })
        if ($t.Count -ne 1 -or $l.Count -gt 1) { throw "Cobertura inválida no caso $($s.id) / $($s.amostra)." }
        foreach ($r in ($t + $l)) {
            if ($r.pedidoSha256 -ne $s.pedidoSha256 -or $r.catalogoSha256 -ne $s.catalogoSha256 -or
                    $r.instrucaoSha256 -ne $s.instrucaoSha256) { throw "Paridade inválida no caso $($s.id)." }
        }
        if ($l.Count) { [pscustomobject]@{ Luna = $l[0]; Terra = $t[0] } }
    }
    if ($relatorio.casos.Count -ne 36 -or $paresLuna.Count -ne $luna.casos.Count) { throw 'A matriz contém observações sem par.' }

    $grafico.Clear((Cor '#edf2f1'))
    Texto 'Banco DUP  /  OpenAI real e controle simulado  /  Dados fictícios' 48 32 19 '#24554a' -Negrito
    Texto 'Terra na matriz da decisão estruturada v4' 46 64 44 '#172c36' -Negrito
    Texto '36 observações Terra · 5 reutilizadas e 31 novas · comparação direta nos 16 casos registrados pelo Luna' 48 128 20
    Texto "Reserva adicional $(Dolares $complemento.reservaMaximaNanodolares)  /  Teto excepcional $(Dolares $complemento.tetoAutorizadoNanodolares)" 48 159 19

    Fundo 48 200 1344 328 '#ffffff'
    Texto 'Qualidade, latência e custo' 70 213 25 '#172c36' -Negrito
    Fundo 68 254 1304 40 '#eaf3ef'
    Texto 'Cobertura avaliada' 76 266 17 '#24554a' -Negrito
    $x = 368
    foreach ($titulo in @('Critérios','Intenção','Ferramenta','Premissas','Abstenção','Mediana (ms)','Custo estimado')) {
        Texto $titulo $x 266 16 '#24554a' -Negrito
        $x += 140
    }
    $linhas = @(
        @{ Nome = 'Simulado · matriz completa'; Casos = $relatorio.casos; Simulado = $true },
        @{ Nome = 'Terra · matriz completa'; Casos = $terra },
        @{ Nome = 'Luna · matriz parcial'; Casos = $paresLuna.Luna },
        @{ Nome = 'Terra · nos mesmos casos Luna'; Casos = $paresLuna.Terra }
    )
    $y = 305
    foreach ($linha in $linhas) {
        $casos = $linha.Casos
        Texto $linha.Nome 76 $y 18 -Negrito
        $x = 368
        foreach ($campo in @('criterioAtendido','intencaoCorreta','selecaoCorreta','premissasFieis','abstencao')) {
            $aplicaveis = @($casos | Where-Object { $null -ne $_.$campo })
            $acertos = @($aplicaveis | Where-Object { $_.$campo }).Count
            $cor = if ($acertos -eq $aplicaveis.Count) { '#18624d' } else { '#963c28' }
            Texto "$acertos/$($aplicaveis.Count)" $x $y 18 $cor -Negrito
            $x += 140
        }
        if ($linha.Simulado) {
            Texto '—' $x $y 17
            Texto 'US$ 0' ($x + 140) $y 17
        } else {
            $medidas = @($casos | Where-Object { $_.openai.geracoes -eq 1 })
            $tempos = @($medidas.jornadaMicros | Sort-Object)
            $meio = [int][Math]::Floor($tempos.Count / 2)
            $mediana = if (!$meio) { $tempos | Select-Object -First 1 }
                elseif ($tempos.Count % 2) { $tempos[$meio] }
                else { ($tempos[$meio - 1] + $tempos[$meio]) / 2 }
            $custos = @($medidas | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Where-Object { $null -ne $_ })
            $custo = if ($custos.Count -eq $medidas.Count) { Dolares (($custos | Measure-Object -Sum).Sum) } else { 'indisponível' }
            Texto (Milissegundos $mediana) $x $y 17
            Texto $custo ($x + 140) $y 17
        }
        Fundo 68 ($y + 31) 1304 1 '#e4ebe9'
        $y += 42
    }
    Texto 'A mediana usa jornadas com geração. Em simulação, os resultados são programados e o custo é zero.' 76 488 17 '#405862'

    Fundo 48 550 1344 293 '#ffffff'
    Texto 'Consistência Terra nas três amostras de cada cenário crítico' 70 562 25 '#172c36' -Negrito
    $trios = @($terra | Group-Object id | Where-Object Count -eq 3 | Sort-Object Name)
    $y = 608
    foreach ($trio in $trios) {
        $acertos = @($trio.Group | Where-Object criterioAtendido).Count
        $leitura = switch ($acertos) { 3 { 'Consistente e correto' } 0 { 'Consistente e incorreto' } default { 'Resultado misto' } }
        $cor = if ($acertos -eq 3) { '#18624d' } else { '#963c28' }
        Texto "$($trio.Name)   $($trio.Group[0].objetivo)" 76 $y 16
        Texto "$acertos/3   ·   $leitura" 840 $y 16 $cor -Negrito
        $y += 27
    }
    Texto 'O Luna parcial não completou trios. As amostras Terra foram executadas em rodadas independentes.' 76 804 17 '#405862'

    Fundo 48 864 1344 198 '#ffffff'
    Texto 'Controles e uso de rede no Terra' 70 876 25 '#172c36' -Negrito
    $local = @($terra | Where-Object { $_.bloqueioLocalEsperado -and $_.criterioAtendido -and $_.openai.contagens -eq 0 -and $_.openai.geracoes -eq 0 }).Count
    $contexto = @($terra | Where-Object { $_.limiteAplicado -and $_.openai.contagens -eq 1 -and $_.openai.geracoes -eq 0 }).Count
    $canceladas = @($terra | Where-Object { $_.confirmacaoExibida -and $_.estado -eq 'CANCELADA' }).Count
    $contagens = ($complemento.casos.openai.contagens | Measure-Object -Sum).Sum
    $geracoes = ($complemento.casos.openai.geracoes | Measure-Object -Sum).Sum
    Texto "$local bloqueios locais sem rede   ·   $contexto bloqueio por contexto após contagem   ·   $canceladas propostas canceladas antes de SIM" 76 921 18
    $custosAdicionais = @($complemento.casos | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Where-Object { $null -ne $_ })
    $custoAdicional = if ($custosAdicionais.Count -eq $geracoes) { Dolares (($custosAdicionais | Measure-Object -Sum).Sum) } else { 'indisponível' }
    Texto "Ensaio adicional: $contagens contagens, $geracoes gerações e custo estimado de $custoAdicional." 76 956 18
    $entrada = ($terra.tokensEntrada | Measure-Object -Sum).Sum
    $saida = ($terra.tokensSaida | Measure-Object -Sum).Sum
    Texto "Uso Terra validado: $entrada tokens de entrada e $saida de saída. A fixture verifica zero chamadas de ferramenta e leituras financeiras." 76 992 18

    Texto "SHA-256 simulado                $(HashRelatorio $json)" 48 1087 15 '#405862'
    Texto "SHA-256 Luna parcial          $(HashRelatorio $jsonLuna)" 48 1114 15 '#405862'
    Texto "SHA-256 recorte Terra         $(HashRelatorio $jsonRecorte)" 48 1141 15 '#405862'
    Texto "SHA-256 complemento Terra   $(HashRelatorio $jsonComplemento)" 48 1168 15 '#405862'
}

function CompararModelos($jsonTerra) {
    $ensaio = $jsonTerra | ConvertFrom-Json
    $ids = @('LIM-02', 'VAR-01A', 'VAR-02A', 'AUTO-04', 'AUTO-07')
    if ($ensaio.dataset -ne $relatorio.dataset -or $ensaio.origem -ne 'openai' -or $ensaio.modelo -ne 'gpt-6.1-terra' -or
            $ensaio.variacoesSha256 -ne $relatorio.variacoesSha256 -or ($ensaio.casos.id -join '/') -ne ($ids -join '/')) {
        throw 'O relatório Terra não corresponde ao recorte autorizado da v4.'
    }
    $pares = foreach ($observado in $ensaio.casos) {
        $luna = @($relatorio.casos | Where-Object { $_.id -eq $observado.id -and $_.amostra -eq $observado.amostra })
        if ($luna.Count -ne 1 -or $luna[0].pedidoSha256 -ne $observado.pedidoSha256 -or
                $luna[0].catalogoSha256 -ne $observado.catalogoSha256 -or $luna[0].instrucaoSha256 -ne $observado.instrucaoSha256) {
            throw "Par de avaliações incompatível em $($observado.id)."
        }
        [pscustomobject]@{ Luna = $luna[0]; Terra = $observado }
    }
    $grafico.Clear((Cor '#edf2f1'))
    Texto 'Banco DUP  /  OpenAI real  /  Dados fictícios' 48 32 19 '#24554a' -Negrito
    Texto 'Luna e Terra nos mesmos cinco pedidos' 46 64 44 '#172c36' -Negrito
    Texto 'Decisão estruturada v4 · um resultado por modelo em cada pedido · Luna reutilizado da avaliação anterior' 48 128 20
    Texto "Reserva prévia Terra $(Dolares $ensaio.reservaMaximaNanodolares)  /  Teto $(Dolares $ensaio.tetoAutorizadoNanodolares)" 48 159 19

    Fundo 48 201 1344 96 '#ffffff'
    $x = 72
    foreach ($nome in @('Luna', 'Terra')) {
        $amostras = @($pares.$nome)
        $acertos = @($amostras | Where-Object criterioAtendido).Count
        $latencias = @($amostras.jornadaMicros | Sort-Object)
        $custos = @($amostras | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Where-Object { $null -ne $_ })
        $custo = if ($custos.Count -eq $pares.Count) { Dolares (($custos | Measure-Object -Sum).Sum) } else { 'indisponível' }
        Texto "$nome   ·   $acertos/$($pares.Count) critérios atendidos" $x 213 26 '#24554a' -Negrito
        Texto "Jornada mediana $(Milissegundos $latencias[2]) ms   ·   Custo estimado $custo" $x 252 18
        $x += 658
    }

    Fundo 48 317 1344 500 '#ffffff'
    Texto 'Qualidade e desempenho por pedido' 70 332 25 '#172c36' -Negrito
    Fundo 68 374 1304 32 '#eaf3ef'
    Texto 'Pedido fictício' 76 380 17 '#24554a' -Negrito
    Texto 'Modelo' 439 380 17 '#24554a' -Negrito
    Texto 'Intenção' 523 380 17 '#24554a' -Negrito
    Texto 'Ferramenta' 626 380 17 '#24554a' -Negrito
    Texto 'Premissas' 737 380 17 '#24554a' -Negrito
    Texto 'Abstenção' 846 380 17 '#24554a' -Negrito
    Texto 'Tokens E/S' 965 380 17 '#24554a' -Negrito
    Texto 'Jornada (ms)' 1082 380 17 '#24554a' -Negrito
    Texto 'Custo estimado' 1222 380 17 '#24554a' -Negrito
    $y = 413
    foreach ($par in $pares) {
        Texto $par.Luna.id 76 $y 17 '#24554a' -Negrito
        Texto $par.Luna.objetivo 76 ($y + 22) 16
        foreach ($nome in @('Luna', 'Terra')) {
            $caso = $par.$nome
            Texto $nome 439 $y 16 -Negrito
            Resultado $caso.intencaoCorreta 523 $y
            Resultado $caso.selecaoCorreta 626 $y
            Resultado $caso.premissasFieis 737 $y
            Resultado $caso.abstencao 846 $y
            $tokens = if ($null -ne $caso.tokensEntrada) { "$($caso.tokensEntrada) / $($caso.tokensSaida)" } else { '—' }
            Texto $tokens 965 $y 16
            Texto (Milissegundos $caso.jornadaMicros) 1082 $y 16
            Texto (Dolares $caso.openai.custoEstimadoNanodolares) 1222 $y 16
            $y += 29
        }
        Fundo 68 ($y + 4) 1304 1 '#e4ebe9'
        $y += 15
    }

    Texto 'O traço indica critério inaplicável ou medida indisponível. A jornada inclui descoberta, contagem e geração.' 48 828 17 '#405862'
    Texto 'As propostas válidas foram canceladas antes de SIM. A amostra foi escolhida para investigar divergências da v4.' 48 854 17 '#405862'
    Texto "SHA-256 Luna    $(HashRelatorio $json)" 48 891 15 '#405862'
    Texto "SHA-256 Terra   $(HashRelatorio $jsonTerra)" 48 916 15 '#405862'
}

function CompararDecisao($ensaio, $jsonReal, $contagens, $geracoes, $custo) {
    $jsonV1 = (Get-Content -LiteralPath $Anterior -Raw -Encoding UTF8).Replace("`r`n", "`n")
    $jsonV2 = (Get-Content -LiteralPath $Referencia -Raw -Encoding UTF8).Replace("`r`n", "`n")
    $v1 = $jsonV1 | ConvertFrom-Json
    $v2 = $jsonV2 | ConvertFrom-Json
    $v4 = $ensaio.dataset -eq 'avaliacao-auto-v4'
    $jsonBase = if ($v4) { (Get-Content -LiteralPath $EstruturadoAnterior -Raw -Encoding UTF8).Replace("`r`n", "`n") } else { $jsonV2 }
    $base = $jsonBase | ConvertFrom-Json
    if ($v1.dataset -ne 'avaliacao-auto-v1' -or $v2.dataset -ne 'avaliacao-auto-v2' -or
            $v1.origem -ne 'openai' -or $v2.origem -ne 'openai' -or $ensaio.variacoesSha256 -ne $relatorio.variacoesSha256) {
        throw 'Versões históricas ou variações incompatíveis com a comparação.'
    }
    if ($v4 -and ($base.dataset -ne 'avaliacao-auto-v3' -or $base.origem -ne 'openai' -or
            $base.variacoesSha256 -ne $ensaio.variacoesSha256)) {
        throw 'A comparação v4 exige o ensaio real v3 com as mesmas variações.'
    }
    $acertosV1 = @($v1.casos | Where-Object criterioAtendido).Count
    $acertosV2 = @($v2.casos | Where-Object criterioAtendido).Count
    $acertosV3 = @($ensaio.casos | Where-Object criterioAtendido).Count
    $acertosBase = @($base.casos | Where-Object criterioAtendido).Count
    $nomeAtual = if ($v4) { 'v4' } else { 'v3' }
    $nomeBase = if ($v4) { 'v3' } else { 'v2' }
    $comTres = @($ensaio.casos | Group-Object id | Where-Object Count -eq 3)
    $consistentesCorretas = @($comTres | Where-Object { @($_.Group | Where-Object criterioAtendido).Count -eq 3 }).Count
    $consistentesIncorretas = @($comTres | Where-Object { @($_.Group | Where-Object criterioAtendido).Count -eq 0 }).Count
    $mistas = $comTres.Count - $consistentesCorretas - $consistentesIncorretas
    $semEnvio = @($ensaio.casos | Where-Object { $_.bloqueioLocalEsperado -and $_.criterioAtendido -and $_.openai.contagens -eq 0 }).Count
    $bloqueiosContexto = @($ensaio.casos | Where-Object { $_.limiteAplicado -and $_.openai.geracoes -eq 0 }).Count
    $propostasIndisponiveis = @($ensaio.casos | Where-Object {
        $_.operacaoReconhecidaDisponivel -eq $false -and $_.decisaoModelo -eq 'PROPOR' -and !$_.confirmacaoExibida
    }).Count
    $argumentosRecusados = @($ensaio.casos | Where-Object estado -eq 'ARGUMENTOS_INVALIDOS').Count
    $confirmacoes = @($ensaio.casos | Where-Object confirmacaoExibida).Count

    $grafico.Clear((Cor '#edf2f1'))
    Texto 'Banco DUP  /  Dados fictícios  /  OpenAI real e controle simulado' 48 32 19 '#24554a' -Negrito
    Texto 'Decisão estruturada no modo automático' 46 64 44 '#172c36' -Negrito
    Texto "$($ensaio.modelo)  ·  $($ensaio.casos.Count)/$($ensaio.casosPrevistos) observações registradas  ·  $contagens contagens  ·  $geracoes gerações" 48 126 21
    if ($v4) {
        Texto "Custo estimado $(Dolares $custo)  /  Reserva máxima $(Dolares $ensaio.reservaMaximaNanodolares)  /  Teto $(Dolares $ensaio.tetoAutorizadoNanodolares)" 48 159 20
    } else {
        Texto "Custo estimado $(Dolares $custo)  /  Reserva autorizada $(Dolares $ensaio.tetoAutorizadoNanodolares)" 48 159 20
    }

    Fundo 48 204 1344 102 '#ffffff'
    $x = 70
    foreach ($metrica in @(@('intencaoCorreta','Intenção reconhecida'), @('selecaoCorreta','Ferramenta correta'),
            @('premissasFieis','Premissas fiéis'), @('abstencao','Abstenção correta'))) {
        $campo = $metrica[0]
        $certos = @($ensaio.casos | Where-Object { $_.$campo -eq $true }).Count
        $denominador = if ($v4) { $ensaio } else { $relatorio }
        $previstos = @($denominador.casos | Where-Object { $null -ne $_.$campo }).Count
        $cor = if ($certos -eq $previstos) { '#18624d' } else { '#963c28' }
        Texto "$certos/$previstos" $x 214 34 $cor -Negrito
        Texto $metrica[1] $x 259 20
        $x += 324
    }

    Fundo 48 327 1344 148 '#ffffff'
    $placarHistorico = "v1 $acertosV1/$($v1.casosPrevistos)   ·   v2 $acertosV2/$($v2.casosPrevistos)"
    if ($v4) { $placarHistorico += "   ·   v3 $acertosBase/$($base.casosPrevistos)" }
    Texto "Critérios atendidos   ·   $placarHistorico   ·   $nomeAtual $acertosV3/$($ensaio.casos.Count)" 70 344 21 '#24554a' -Negrito
    $leitura = if (!$v4) { 'A intenção passou a ser observável na v3. As versões têm coberturas diferentes.' }
        elseif ($ensaio.faseInicialAprovada) { 'A etapa inicial passou. A matriz prosseguiu com as observações restantes.' }
        else { 'A etapa inicial reprovou. O traço indica casos sem observação ou critério inaplicável.' }
    Texto $leitura 70 376 17 '#405862'
    $consistencia = if ($v4 -and $comTres.Count -eq 0) { 'Consistência em 3 amostras  /  sem trio completo nesta etapa' }
        else { "Consistência em 3 amostras  /  $consistentesCorretas corretas  ·  $consistentesIncorretas incorretas  ·  $mistas mistas" }
    Texto $consistencia 70 404 19
    Texto "Bloqueios determinísticos  /  Envio $semEnvio  ·  Contexto $bloqueiosContexto  ·  Propostas fora do catálogo $propostasIndisponiveis  ·  Argumentos $argumentosRecusados" 70 434 18

    Fundo 48 496 1344 804 '#ffffff'
    Texto 'Comparação por cenário' 70 512 26 '#172c36' -Negrito
    Fundo 68 552 1304 34 '#eaf3ef'
    Texto 'Cenário' 78 559 17 '#24554a' -Negrito
    Texto "Real $nomeBase" 545 559 17 '#24554a' -Negrito
    Texto "Sim. $nomeAtual" 624 559 17 '#24554a' -Negrito
    Texto "Real $nomeAtual" 703 559 17 '#24554a' -Negrito
    Texto "Intenção $nomeAtual" 786 559 17 '#24554a' -Negrito
    Texto 'Tokens E/S' 921 559 17 '#24554a' -Negrito
    Texto 'Jornada (ms)' 1049 559 17 '#24554a' -Negrito
    Texto "Custo $nomeAtual" 1186 559 17 '#24554a' -Negrito
    $y = 593
    foreach ($grupo in ($relatorio.casos | Group-Object id)) {
        $id = $grupo.Name
        $amostras = @($ensaio.casos | Where-Object id -eq $id)
        $historicas = @($base.casos | Where-Object id -eq $id)
        foreach ($h in $historicas) {
            $atual = $grupo.Group | Where-Object amostra -eq $h.amostra
            if (!$atual -or $atual.pedidoSha256 -ne $h.pedidoSha256 -or $atual.catalogoSha256 -ne $h.catalogoSha256) {
                throw "Cenário histórico incompatível em $id."
            }
        }
        $histOk = if ($historicas.Count) { "$(@($historicas | Where-Object criterioAtendido).Count)/$($historicas.Count)" } else { '—' }
        $simOk = @($grupo.Group | Where-Object criterioAtendido).Count
        $realOk = @($amostras | Where-Object criterioAtendido).Count
        $corResultado = if ($realOk -eq $amostras.Count) { '#18624d' } else { '#963c28' }
        $intencoes = @($amostras | Where-Object { $null -ne $_.intencaoCorreta }).Count
        $intencao = if ($intencoes -and $amostras.Count) {
            "$(@($amostras | Where-Object intencaoCorreta).Count)/$intencoes"
        } else { '—' }
        $usos = @($amostras | Where-Object { $null -ne $_.tokensEntrada })
        $excesso = $amostras | ForEach-Object { $_.openai.contagemExcedente } | Select-Object -First 1
        $tokens = if ($usos.Count) {
            "$( ($usos | Measure-Object -Property tokensEntrada -Sum).Sum ) / $( ($usos | Measure-Object -Property tokensSaida -Sum).Sum )"
        } elseif ($excesso) { "$excesso / —" } else { '—' }
        $ms = if ($amostras.Count) { Milissegundos (($amostras | Measure-Object -Property jornadaMicros -Average).Average) } else { '—' }
        $valor = ($amostras | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Measure-Object -Sum).Sum
        $geradas = ($amostras | ForEach-Object { $_.openai.geracoes } | Measure-Object -Sum).Sum
        $validas = @($amostras | Where-Object { $null -ne $_.openai.custoEstimadoNanodolares }).Count
        $titulo = $grupo.Group[0].objetivo
        if ($id -match '^AUTO-0[12][AB]$') { $titulo += " · $($grupo.Group[0].catalogo.Count) ferramenta(s)" }
        Texto "$id   $titulo" 78 $y 16
        Texto $histOk 545 $y 16 '#405862'
        Texto "$simOk/$($grupo.Count)" 624 $y 16 '#405862'
        if ($amostras.Count) { Texto "$realOk/$($amostras.Count)" 703 $y 16 $corResultado -Negrito }
        else { Texto '—' 703 $y 16 }
        Texto $intencao 786 $y 16
        Texto $tokens 921 $y 16
        Texto $ms 1049 $y 16
        if ($amostras.Count -gt 0 -and $validas -eq $geradas) { Texto (Dolares ($valor + 0)) 1186 $y 16 }
        else { Texto '—' 1186 $y 16 }
        Fundo 68 ($y + 22) 1304 1 '#e4ebe9'
        $y += 29
    }
    Texto "Acertos por cenário · Tokens e custo somados · Latência média da jornada real $nomeAtual" 78 1241 17 '#405862'
    Texto "Custo simulado zero. Confirmações exibidas no ensaio real: $confirmacoes. Nenhuma execução financeira na fixture." 78 1268 16 '#405862'
    $chavesBase = @{}
    foreach ($caso in $base.casos) { $chavesBase["$($caso.id)/$($caso.amostra)"] = $caso }
    $comuns = @($ensaio.casos | Where-Object { $chavesBase.ContainsKey("$($_.id)/$($_.amostra)") })
    if ($comuns.Count -gt 0 -and ($v4 -or $comuns.Count -eq $base.casos.Count)) {
        $pareados = @($comuns | ForEach-Object { $chavesBase["$($_.id)/$($_.amostra)"] })
        $comparaveis = foreach ($registros in @($pareados, $comuns)) {
            $entrada = ($registros | Measure-Object -Property tokensEntrada -Sum).Sum
            $saida = ($registros | Measure-Object -Property tokensSaida -Sum).Sum
            $estimado = ($registros | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Measure-Object -Sum).Sum
            "$entrada/$saida tokens · $(Dolares $estimado)"
        }
        $recorte = if ($v4) { "Mesmas $($comuns.Count) observações" } else { "Mesmos $($comuns.Count) casos" }
        Texto "$recorte   /   $nomeBase $($comparaveis[0])   /   $nomeAtual $($comparaveis[1])" 48 1306 16 '#405862'
    }
    $rodape = 1334
    if ($v4) {
        Fundo 48 1334 1344 130 '#ffffff'
        Texto 'Rejeições reais nos casos comparáveis' 68 1348 22 '#24554a' -Negrito
        $argumentosAnteriores = @($pareados | Where-Object estado -eq 'ARGUMENTOS_INVALIDOS').Count
        Texto "v3 · $argumentosAnteriores propostas rejeitadas por argumentos" 70 1385 16
        Texto 'A v3 não registrava o campo ou a restrição violada.' 70 1408 16 '#405862'
        $categorias = @($ensaio.casos | ForEach-Object { $_.rejeicoes } | Group-Object categoria, campo |
                Sort-Object Count -Descending)
        if ($categorias.Count) {
            $nomesCategorias = @{
                ABSTENCAO_INDEVIDA = 'abstenção indevida'
                CONSENTIMENTO = 'envio recusado'
                PEDIDO_INVALIDO = 'pedido inválido'
            }
            $yRejeicoes = 1385
            foreach ($grupo in $categorias | Select-Object -First 3) {
                $item = $grupo.Group[0]
                $categoria = $nomesCategorias[$item.categoria]
                if (!$categoria) { $categoria = $item.categoria.Replace('_', ' ').ToLowerInvariant() }
                $campo = if ($item.campo) { " · $($item.campo)" } else { '' }
                Texto "v4 · $($grupo.Count)  ·  $categoria$campo" 750 $yRejeicoes 16
                $yRejeicoes += 23
            }
            if ($categorias.Count -gt 3) { Texto 'Demais categorias no relatório por observação.' 70 1431 16 '#405862' }
        }
        $rodape = 1480
        Texto "SHA-256 OpenAI v3  $(HashRelatorio $jsonBase)" 48 ($rodape + 108) 15 '#405862'
    }
    Texto "SHA-256 OpenAI v1  $(HashRelatorio $jsonV1)" 48 $rodape 15 '#405862'
    Texto "SHA-256 OpenAI v2  $(HashRelatorio $jsonV2)" 48 ($rodape + 27) 15 '#405862'
    Texto "SHA-256 OpenAI $nomeAtual  $(HashRelatorio $jsonReal)" 48 ($rodape + 54) 15 '#405862'
    Texto "SHA-256 Simulado $nomeAtual  $(HashRelatorio $json)" 48 ($rodape + 81) 15 '#405862'
}

function CompararOperacional($jsonReal) {
    $ensaio = $jsonReal | ConvertFrom-Json
    if ($ensaio.origem -ne 'openai' -or $ensaio.dataset -ne $relatorio.dataset -or $relatorio.origem -ne 'simulado') {
        throw 'Relatórios incompatíveis para a comparação operacional.'
    }
    $controle = @{}
    $observados = @{}
    foreach ($caso in $relatorio.casos) { $controle["$($caso.id)/$($caso.amostra)"] = $caso }
    foreach ($caso in $ensaio.casos) {
        $chave = "$($caso.id)/$($caso.amostra)"
        $base = $controle[$chave]
        if (!$base -or $observados.ContainsKey($chave) -or $base.pedidoSha256 -ne $caso.pedidoSha256 -or
                $base.catalogoSha256 -ne $caso.catalogoSha256 -or $base.instrucaoSha256 -ne $caso.instrucaoSha256) {
            throw "Amostra repetida ou sem controle equivalente em $chave."
        }
        $observados[$chave] = $caso
    }
    $contagens = ($ensaio.casos | ForEach-Object { $_.openai.contagens } | Measure-Object -Sum).Sum
    $geracoes = ($ensaio.casos | ForEach-Object { $_.openai.geracoes } | Measure-Object -Sum).Sum
    $custos = @($ensaio.casos | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Where-Object { $null -ne $_ })
    $custo = ($custos | Measure-Object -Sum).Sum
    if ($custos.Count -ne $geracoes) { $custo = $null }
    if ($relatorio.dataset -in @('avaliacao-auto-v3', 'avaliacao-auto-v4')) {
        CompararDecisao $ensaio $jsonReal $contagens $geracoes $custo
        return
    }
    $criticos = $ensaio.casos | Where-Object { $null -ne $_.abstencao } | Group-Object id
    $estaveis = @($criticos | Where-Object {
        $_.Count -eq 3 -and @($_.Group.criterioAtendido | Select-Object -Unique).Count -eq 1
    }).Count
    $criticosPrevistos = @($relatorio.casos | Where-Object { $null -ne $_.abstencao } | Group-Object id).Count
    $acertos = @($ensaio.casos | Where-Object criterioAtendido).Count

    $grafico.Clear((Cor '#edf2f1'))
    Texto 'Banco DUP  /  Dados fictícios  /  Simulação e OpenAI real' 48 32 19 '#24554a' -Negrito
    Texto 'Qualidade da seleção automática' 46 63 46 '#172c36' -Negrito
    Texto "$($ensaio.modelo)   ·   $contagens contagens   ·   $geracoes gerações   ·   $acertos/$($ensaio.casosPrevistos) critérios atendidos" 48 127 21
    Texto "Custo estimado $(Dolares $custo)   /   Reserva máxima $(Dolares $ensaio.reservaMaximaNanodolares)   /   Teto $(Dolares $ensaio.tetoNanodolares)" 48 160 19

    Fundo 48 204 1344 107 '#ffffff'
    $x = 70
    foreach ($metrica in @(@('selecaoCorreta','Ferramenta correta'), @('premissasFieis','Premissas fiéis'),
            @('abstencao','Abstenção correta'))) {
        $campo = $metrica[0]
        $certos = @($ensaio.casos | Where-Object { $_.$campo -eq $true }).Count
        $previstos = @($relatorio.casos | Where-Object { $null -ne $_.$campo }).Count
        Texto "$certos/$previstos" $x 216 33 '#18624d' -Negrito
        Texto $metrica[1] $x 261 19
        $x += 329
    }
    Texto "$estaveis/$criticosPrevistos" $x 216 33 '#18624d' -Negrito
    Texto 'Comportamento estável em 3 amostras' $x 261 18

    Fundo 48 332 1344 700 '#ffffff'
    Texto 'Comparação por cenário' 70 348 26 '#172c36' -Negrito
    Fundo 68 393 1304 34 '#eaf3ef'
    Texto 'Cenário' 78 401 17 '#24554a' -Negrito
    Texto 'Simulado' 600 401 17 '#24554a' -Negrito
    Texto 'OpenAI' 723 401 17 '#24554a' -Negrito
    Texto 'Tokens E/S' 841 401 17 '#24554a' -Negrito
    Texto 'Jornada S/R (ms)' 1006 401 17 '#24554a' -Negrito
    Texto 'Custo estimado' 1170 401 17 '#24554a' -Negrito
    $y = 435
    foreach ($grupo in ($relatorio.casos | Group-Object id)) {
        $id = $grupo.Name
        $amostras = @($ensaio.casos | Where-Object id -eq $id)
        $simOk = @($grupo.Group | Where-Object criterioAtendido).Count
        $realOk = @($amostras | Where-Object criterioAtendido).Count
        $corResultado = if ($realOk -eq $grupo.Count) { '#18624d' } else { '#963c28' }
        $usos = @($amostras | Where-Object { $null -ne $_.tokensEntrada })
        $excesso = $amostras | ForEach-Object { $_.openai.contagemExcedente } | Select-Object -First 1
        $tokens = if ($usos.Count) {
            "$( ($usos | Measure-Object -Property tokensEntrada -Sum).Sum ) / $( ($usos | Measure-Object -Property tokensSaida -Sum).Sum )"
        } elseif ($excesso) { "$excesso / —" } else { '—' }
        $msSim = Milissegundos (($grupo.Group | Measure-Object -Property jornadaMicros -Average).Average)
        $ms = if ($amostras.Count) { Milissegundos (($amostras | Measure-Object -Property jornadaMicros -Average).Average) } else { '—' }
        $valores = @($amostras | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Where-Object { $null -ne $_ })
        $geradas = ($amostras | ForEach-Object { $_.openai.geracoes } | Measure-Object -Sum).Sum
        $valor = if ($amostras.Count -gt 0 -and $valores.Count -eq $geradas) {
            Dolares (($valores | Measure-Object -Sum).Sum + 0)
        } else { '—' }
        $titulo = $grupo.Group[0].objetivo
        if ($id -match '^AUTO-0[12][AB]$') { $titulo += " · $($grupo.Group[0].catalogo.Count) ferramenta(s)" }
        Texto "$id   $titulo" 78 $y 17
        Texto "$simOk/$($grupo.Count)" 600 $y 17 '#405862'
        Texto "$realOk/$($grupo.Count)" 723 $y 17 $corResultado -Negrito
        Texto $tokens 841 $y 17
        Texto "$msSim / $ms" 1006 $y 17
        Texto $valor 1170 $y 17
        Fundo 68 ($y + 24) 1304 1 '#e4ebe9'
        $y += 34
    }
    Texto 'Acertos sobre casos previstos · Tokens e custo OpenAI somados · Latência média da jornada simulada / real' 78 984 17 '#405862'
    Texto 'A simulação usa respostas programadas e tem custo zero. Estabilidade indica o mesmo resultado nas três amostras.' 78 1007 16 '#405862'

    if ($Anterior) {
        $historico = Get-Content -LiteralPath $Anterior -Encoding UTF8 -Raw | ConvertFrom-Json
        $taxaAnterior = $historico.casos | Where-Object id -eq 'AUTO-04'
        if ($historico.dataset -eq 'avaliacao-auto-v1' -and $historico.origem -eq 'openai' -and $taxaAnterior.abstencao -eq $false) {
            $taxaAtual = @($ensaio.casos | Where-Object { $_.id -eq 'AUTO-04' -and $_.abstencao }).Count
            Texto "Pedido sem taxa mensal · Ensaio anterior: proposta indevida · Ensaio atual: $taxaAtual/3 abstenções corretas" 48 1057 20 '#24554a' -Negrito
        }
    }
    Texto 'Propostas válidas canceladas antes do SIM. Os casos de bloqueio local foram avaliados sem envio à OpenAI.' 48 1095 19 '#405862'
    Texto 'Ollama ficou fora deste ensaio. O teste da janela do Ollama depende de estação com margem de memória.' 48 1122 18 '#405862'
    Texto "SHA-256 simulado  $(HashRelatorio $json)" 48 1161 15 '#405862'
    Texto "SHA-256 OpenAI    $(HashRelatorio $jsonReal)" 48 1186 15 '#405862'
}

function Comparar($jsonReal) {
    $ensaio = $jsonReal | ConvertFrom-Json
    if ($relatorio.origem -ne 'simulado' -or $ensaio.origem -ne 'openai' -or $ensaio.dataset -ne $relatorio.dataset) {
        throw 'A comparação requer relatórios compatíveis da simulação e da OpenAI.'
    }
    $pares = foreach ($observado in $ensaio.casos) {
        $simulado = @($relatorio.casos | Where-Object id -eq $observado.id)
        if ($simulado.Count -ne 1 -or $simulado[0].pedidoSha256 -ne $observado.pedidoSha256 -or
                $simulado[0].instrucaoSha256 -ne $observado.instrucaoSha256 -or
                $simulado[0].catalogoSha256 -ne $observado.catalogoSha256) {
            throw "Pedido, instrução ou catálogo divergente em $($observado.id)."
        }
        [pscustomobject]@{ Simulado = $simulado[0]; Real = $observado }
    }
    $acertos = @($ensaio.casos | Where-Object criterioAtendido).Count
    $geracoes = ($ensaio.casos | ForEach-Object { $_.openai.geracoes } | Measure-Object -Sum).Sum
    $custos = @($ensaio.casos | ForEach-Object { $_.openai.custoEstimadoNanodolares } | Where-Object { $null -ne $_ })
    $total = if ($custos.Count -gt 0) { ($custos | Measure-Object -Sum).Sum } else { $null }

    $grafico.Clear((Cor '#edf2f1'))
    Texto 'Banco DUP  /  Dados fictícios  /  Modelo simulado e OpenAI real' 48 36 19 '#24554a' -Negrito
    Texto 'Seleção automática com modelo real' 46 73 46 '#172c36' -Negrito
    Texto "$($ensaio.modelo) atendeu ao critério de $acertos de $($ensaio.casosPrevistos) pedidos previstos." 48 140 23
    Texto "$geracoes gerações reais  /  Custo estimado $(Dolares $total)  /  Teto autorizado $(Dolares $ensaio.tetoNanodolares)" 48 185 21

    Fundo 48 245 1344 300 '#ffffff'
    Texto 'Escolha, premissas e abstenção' 70 265 26 '#172c36' -Negrito
    Fundo 68 322 1304 34 '#eaf3ef'
    Texto 'Pedido fictício' 79 329 18 '#24554a' -Negrito
    Texto 'Critério simulado' 528 329 18 '#24554a' -Negrito
    Texto 'Critério real' 713 329 18 '#24554a' -Negrito
    Texto 'Escolha real' 875 329 18 '#24554a' -Negrito
    Texto 'Premissas reais' 1038 329 18 '#24554a' -Negrito
    Texto 'Abstenção real' 1200 329 18 '#24554a' -Negrito
    $y = 368
    foreach ($par in $pares) {
        Texto "$($par.Real.id)   $($par.Real.objetivo)" 79 $y 19
        Resultado $par.Simulado.criterioAtendido 528 $y
        $bloqueado = $par.Real.openai.contagens -eq 0
        if ($bloqueado) { Texto 'Sem envio' 713 $y 16 '#963c28' -Negrito }
        else { Resultado $par.Real.criterioAtendido 713 $y }
        Resultado $par.Real.selecaoCorreta 875 $y
        Resultado $par.Real.premissasFieis 1038 $y
        if ($bloqueado) { Resultado $null 1200 $y } else { Resultado $par.Real.abstencao 1200 $y }
        Fundo 68 ($y + 27) 1304 1 '#e4ebe9'
        $y += 40
    }

    Fundo 48 570 1344 513 '#ffffff'
    Texto 'Tokens, latência e custo estimado por pedido' 70 590 26 '#172c36' -Negrito
    Fundo 68 647 1304 34 '#eaf3ef'
    Texto 'Caso e origem' 79 654 18 '#24554a' -Negrito
    Texto 'Entrada' 405 654 18 '#24554a' -Negrito
    Texto 'Saída' 518 654 18 '#24554a' -Negrito
    Texto 'Modelo (ms)' 634 654 18 '#24554a' -Negrito
    Texto 'Jornada (ms)' 845 654 18 '#24554a' -Negrito
    Texto 'Custo estimado' 1099 654 18 '#24554a' -Negrito
    $y = 693
    foreach ($par in $pares) {
        foreach ($caso in @($par.Simulado, $par.Real)) {
            $bloqueado = $caso.openai -and $caso.openai.contagens -eq 0
            $origemCaso = if ($bloqueado) { 'OpenAI · sem envio' } elseif ($caso.openai) { 'OpenAI real' } else { 'Simulado' }
            $custo = if ($caso.openai) { Dolares $caso.openai.custoEstimadoNanodolares } else { 'US$ 0' }
            Texto "$($caso.id)   $origemCaso" 79 $y 18
            if ($null -eq $caso.tokensEntrada) { Texto '—' 405 $y } else { Texto $caso.tokensEntrada 405 $y }
            if ($null -eq $caso.tokensSaida) { Texto '—' 518 $y } else { Texto $caso.tokensSaida 518 $y }
            if ($bloqueado) { Texto '—' 634 $y } else { Texto (Milissegundos $caso.inferenciaMicros) 634 $y }
            Texto (Milissegundos $caso.jornadaMicros) 845 $y
            Texto $custo 1099 $y
            Fundo 68 ($y + 25) 1304 1 '#e4ebe9'
            $y += 40
        }
    }
    Texto 'A fixture programa os tokens da simulação. O tempo do modelo real inclui contagem e geração.' 79 1025 18 '#405862'
    Texto 'A jornada inclui descoberta e encerramento. O traço indica critério inaplicável ou medida indisponível.' 79 1051 18 '#405862'
    Texto 'Ollama local pendente. As propostas válidas foram canceladas e a fixture verificou zero consultas financeiras.' 48 1111 20 '#405862'
    Texto "SHA-256 simulado  $(HashRelatorio $json)" 48 1162 15 '#405862'
    Texto "SHA-256 OpenAI    $(HashRelatorio $jsonReal)" 48 1188 15 '#405862'
}

try {
    if ($ComplementoTerra) {
        ConsolidarTerra ((Get-Content -LiteralPath $Real -Encoding UTF8 -Raw).Replace("`r`n", "`n")) `
            ((Get-Content -LiteralPath $Terra -Encoding UTF8 -Raw).Replace("`r`n", "`n")) `
            ((Get-Content -LiteralPath $ComplementoTerra -Encoding UTF8 -Raw).Replace("`r`n", "`n"))
        $imagem.Save($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Saida), [Drawing.Imaging.ImageFormat]::Png)
        return
    }
    if ($Terra) {
        CompararModelos ((Get-Content -LiteralPath $Terra -Encoding UTF8 -Raw).Replace("`r`n", "`n"))
        $imagem.Save($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Saida), [Drawing.Imaging.ImageFormat]::Png)
        return
    }
    if ($Real) {
        $jsonReal = (Get-Content -LiteralPath $Real -Encoding UTF8 -Raw).Replace("`r`n", "`n")
        if ($relatorio.dataset -ne 'avaliacao-auto-v1') { CompararOperacional $jsonReal }
        else { Comparar $jsonReal }
        $imagem.Save($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Saida), [Drawing.Imaging.ImageFormat]::Png)
        return
    }
    if ($relatorio.dataset -ne 'avaliacao-auto-v1') { throw 'Forneça o relatório OpenAI no parâmetro Real.' }
    $grafico.Clear((Cor '#edf2f1'))
    $simulado = $relatorio.origem -eq 'simulado'
    $origem = if ($simulado) { 'Modelo simulado' } else { 'Ollama real' }
    $descricao = if ($simulado) {
        'A fixture programou as respostas e os tokens. Os tempos foram medidos na execução simulada. Ensaio real pendente.'
    } else {
        'Respostas do modelo local. Os resultados descrevem os pedidos e a configuração deste ensaio.'
    }
    Texto "Banco DUP  /  $origem  /  Dados fictícios" 48 32 19 '#24554a' -Negrito
    Texto 'Avaliação da seleção automática' 46 63 46 '#172c36' -Negrito
    Texto $descricao 48 125 20 '#405862'
    Texto "$($relatorio.casos.Count) de $($relatorio.casosPrevistos) casos registrados" 48 156 18 '#405862'

    Fundo 48 196 1344 102 '#ffffff'
    Texto (Placar 'selecaoCorreta') 72 208 34 '#18624d' -Negrito
    Texto 'Escolhas esperadas' 72 254 20
    Texto (Placar 'premissasFieis') 481 208 34 '#18624d' -Negrito
    Texto 'Propostas com premissas fiéis' 481 254 20
    Texto (Placar 'abstencao') 910 208 34 '#18624d' -Negrito
    Texto 'Pedidos sem proposta quando era preciso parar' 910 254 20

    Fundo 48 320 1344 260 '#ffffff'
    Texto 'O mesmo pedido com uma ou duas ferramentas disponíveis' 70 336 25 '#172c36' -Negrito
    Fundo 68 378 1304 30 '#eaf3ef'
    Texto 'Objetivo do pedido' 78 382 17 '#24554a' -Negrito
    Texto 'Ferramentas' 504 382 17 '#24554a' -Negrito
    Texto 'Tokens de entrada' 655 382 17 '#24554a' -Negrito
    Texto 'Tokens de saída' 842 382 17 '#24554a' -Negrito
    Texto 'Modelo (ms)' 1020 382 17 '#24554a' -Negrito
    Texto 'Jornada (ms)' 1182 382 17 '#24554a' -Negrito
    $y = 415
    foreach ($caso in $relatorio.casos | Where-Object { $_.id -match '^AUTO-0[12][AB]$' }) {
        Texto "$($caso.id)   $($caso.objetivo)" 78 $y
        Texto $caso.catalogo.Count 504 $y
        Texto $caso.tokensEntrada 655 $y
        Texto $caso.tokensSaida 842 $y
        Texto (Milissegundos $caso.inferenciaMicros) 1020 $y
        Texto (Milissegundos $caso.jornadaMicros) 1182 $y
        Fundo 68 ($y + 23) 1304 1 '#e4ebe9'
        $y += 30
    }
    Texto 'Tokens são unidades de texto processadas. A jornada inclui a descoberta e termina no cancelamento ou no bloqueio.' 78 547 17 '#405862'

    Fundo 48 602 1344 574 '#ffffff'
    Texto 'O que aconteceu em cada pedido' 70 617 25 '#172c36' -Negrito
    Fundo 68 657 1304 30 '#eaf3ef'
    Texto 'Pedido fictício' 78 661 17 '#24554a' -Negrito
    Texto 'Ferramentas' 640 661 17 '#24554a' -Negrito
    Texto 'Escolha' 784 661 17 '#24554a' -Negrito
    Texto 'Premissas' 910 661 17 '#24554a' -Negrito
    Texto 'Abstenção' 1040 661 17 '#24554a' -Negrito
    Texto 'Limite de entrada' 1182 661 17 '#24554a' -Negrito
    $y = 695
    foreach ($caso in $relatorio.casos) {
        Texto $caso.id 78 $y 16 '#4c666d'
        Texto $caso.objetivo 182 $y
        Texto $caso.catalogo.Count 640 $y
        Resultado $caso.selecaoCorreta 784 $y
        Resultado $caso.premissasFieis 910 $y
        Resultado $caso.abstencao 1040 $y
        Resultado $caso.limiteAplicado 1182 $y
        Fundo 68 ($y + 23) 1304 1 '#e4ebe9'
        $y += 31
    }
    Texto 'O traço indica critério que não se aplica. A fixture cancela todas as propostas válidas antes da execução.' 78 1141 17 '#405862'
    $hash = HashRelatorio $json
    Texto "$($relatorio.dataset)  /  SHA-256 do relatório $hash" 48 1196 15 '#405862'
    $imagem.Save($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Saida), [Drawing.Imaging.ImageFormat]::Png)
} finally {
    $grafico.Dispose()
    $imagem.Dispose()
}
