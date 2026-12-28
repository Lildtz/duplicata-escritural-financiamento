import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const [diretorioJson, diretorioHtml, navegador] = process.argv.slice(2);
assert(diretorioJson && diretorioHtml, 'Informe os diretórios de JSON e HTML e, opcionalmente, o executável do Chrome.');

const cenarios = {
    atendido: ['ATENDIDO', null, 1140],
    insuficiente: ['INSUFICIENTE_NO_RECORTE', 'ALVO_NAO_ATINGIDO', 1100],
    'concentracao-excedida': ['INSUFICIENTE_NO_RECORTE', 'CONCENTRACAO_EXCEDIDA', 800],
    indeterminado: ['INDETERMINADO', 'EVIDENCIA_INSUFICIENTE', 700],
    'consulta-bloqueada': ['FALHA', 'AGENDA_INACESSIVEL', 350],
};
const titulos = {
    ATENDIDO: 'Objetivo atingido',
    ALVO_NAO_ATINGIDO: 'Valor insuficiente no recorte consultado',
    CONCENTRACAO_EXCEDIDA: 'Nenhuma composição dentro do teto',
    EVIDENCIA_INSUFICIENTE: 'Dados insuficientes para concluir',
    AGENDA_INACESSIVEL: 'Consulta bloqueada',
};
const explicacoes = {
    ATENDIDO: 'A composição selecionada atingiu o objetivo com o menor excedente entre as combinações admissíveis.',
    ALVO_NAO_ATINGIDO: 'A melhor composição admissível ficou abaixo do objetivo. Ela é apresentada como diagnóstico.',
    CONCENTRACAO_EXCEDIDA: 'Todas as combinações de candidatas excederam o teto de concentração nominal por Sacado.',
    EVIDENCIA_INSUFICIENTE: 'A fotografia tem evidência insuficiente para concluir a seleção e apresentar um líquido estimado.',
};
const motivos = {
    AUSENTE_NA_FOTOGRAFIA: 'Ausente na fotografia',
    INELEGIVEL: 'Inelegível',
    INDETERMINADO: 'Elegibilidade indeterminada',
    PRAZO_EXCEDIDO: 'Vencimento acima do limite individual',
    EVIDENCIA_FINANCEIRA_OU_IMPEDIMENTO: 'Evidência financeira ou impedimento',
    VENCIMENTO_ANTERIOR_A_REFERENCIA: 'Vencimento anterior à data da fotografia',
    VENCIMENTO_NA_DATA_REFERENCIA: 'Vencimento na data da fotografia',
    VALOR_NOMINAL_NAO_POSITIVO: 'Valor nominal não positivo',
    VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO: 'Valor nominal com fração de centavo',
    SALDO_REMANESCENTE_DESCONHECIDO: 'Saldo remanescente desconhecido',
    PRINCIPAL_SOB_EFEITOS_DESCONHECIDO: 'Principal sob efeitos desconhecido',
};
const regimes = {
    REGIME_GERAL_PJ: 'Regime geral PJ',
    SIMPLES_NACIONAL_COMPROVADO: 'Simples Nacional comprovado',
};
const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
const numero = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 20 });
const reais = valor => moeda.format(valor);
const percentual = valor => numero.format(valor) + '%';
const dias = valor => valor + ' dias';
const dataBr = valor => valor.split('-').reverse().join('/');
const escapar = valor => String(valor).replace(/[&<>"']/g, caractere =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[caractere]);

function restricao(nome, limite, observado, situacao) {
    return `<tr><th scope="row">${nome}</th><td>${limite ?? '—'}</td><td>${observado ?? '—'}</td><td>${situacao}</td></tr>`;
}

function restricoes(pedido, composicao, motivo) {
    const teto = pedido.concentracaoNominalMaximaPorSacado;
    const prazo = pedido.prazoMaximoDiasCorridos;
    const maiorParticipacao = composicao?.concentracaoPorSacado.reduce(
        (maior, grupo) => Math.max(maior, Number(grupo.participacaoPercentual)), 0);
    return `<section><h2>Restrições</h2><table><thead><tr>
      <th scope="col">Restrição</th><th scope="col">Limite</th><th scope="col">Observado</th><th scope="col">Situação</th>
      </tr></thead><tbody>
      ${restricao('Concentração nominal por Sacado', teto && percentual(teto),
        composicao && percentual(maiorParticipacao), teto === undefined ? 'Sem limite informado'
            : motivo === 'CONCENTRACAO_EXCEDIDA' ? 'Excedida em todas as combinações'
            : composicao ? 'Atendida' : 'Sem composição avaliada')}
      ${restricao('Vencimento máximo por Duplicata', prazo && dias(prazo),
        composicao && dias(composicao.prazoMaximoObservadoDiasCorridos),
        prazo === undefined ? 'Sem limite informado' : composicao ? 'Atendida' : 'Sem composição apresentada')}
      </tbody></table></section>`;
}

function detalharComposicao(composicao, teto, diagnostico) {
    const custos = [
        ['Saldo remanescente', composicao.saldoRemanescenteTotal],
        ['Desconto financeiro', composicao.encargoFinanceiroTotal],
        ['IOF', composicao.iofTotal],
        ['Tarifa', composicao.tarifa],
    ];
    const barras = composicao.concentracaoPorSacado.map(grupo => `
        <li><div class="legenda"><span>${escapar(grupo.cnpjSacado)}</span>
        <strong>${reais(grupo.totalNominal)} · ${percentual(grupo.participacaoPercentual)}</strong></div>
        <div class="trilho" aria-hidden="true"><div class="barra" style="width:${Number(grupo.participacaoPercentual)}%"></div>
        ${teto === undefined ? '' : `<div class="teto" style="left:${Number(teto)}%"></div>`}</div></li>`).join('');
    const linhas = composicao.duplicatas.map(item => `
        <tr><th scope="row" class="iud">${escapar(item.iud)}</th>
        <td>${escapar(item.cnpjSacado)}</td><td>${dataBr(item.vencimento)}</td>
        <td>${dias(item.diasCorridos)}</td><td>${reais(item.valorNominal)}</td>
        <td>${reais(item.saldoRemanescente)}</td><td>${reais(item.valorAntecipadoAntesDeTributosETarifas)}</td></tr>`).join('');
    return `<div class="duas-colunas"><section><h2>Do saldo ao líquido</h2>
          <dl>${custos.map(([nome, valor]) => `<div><dt>${nome}</dt><dd>${reais(valor)}</dd></div>`).join('')}
          <div class="total"><dt>Líquido estimado</dt><dd>${reais(composicao.valorLiquidoEstimado)}</dd></div></dl></section>
          <section><h2>Concentração nominal por Sacado</h2><p class="nota">
          Nominal da composição de ${reais(composicao.totalNominal)} como base de 100%.
          ${teto === undefined ? '' : `A linha vertical marca o teto de ${percentual(teto)}.`}</p>
          <ul class="barras">${barras}</ul></section></div>
          <section><h2>${diagnostico ? 'Melhor composição admissível' : 'Composição selecionada'}</h2>
          <table><thead><tr><th scope="col">IUD fictício</th><th scope="col">Sacado fictício</th>
          <th scope="col">Vencimento</th><th scope="col">Prazo</th><th scope="col">Nominal</th>
          <th scope="col">Saldo</th><th scope="col">Antecipado¹</th></tr></thead><tbody>${linhas}</tbody></table>
          <p class="nota">¹ Valor antes de IOF e tarifa.</p></section>`;
}

function exclusoesDoRecorte(dados, composicao) {
    const itens = dados.exclusoes.map(item => {
        const detalhes = item.detalhes.map(detalhe => motivos[detalhe] ?? escapar(detalhe));
        if (item.diasCorridos !== undefined) detalhes.push(dias(item.diasCorridos));
        return [item.iud, motivos[item.motivo] ?? escapar(item.motivo), detalhes.join(' · ')];
    });
    if (dados.estado !== 'INDETERMINADO') {
        const contabilizadas = new Set([...dados.exclusoes, ...(composicao?.duplicatas ?? [])].map(item => item.iud));
        const motivo = dados.estado === 'ATENDIDO' ? 'A composição escolhida atingiu a meta com menor excedente'
            : dados.diagnostico ? 'Fora da combinação com maior líquido admissível' : explicacoes[dados.motivo];
        for (const iud of dados.recorte.iudsSolicitados.filter(iud => !contabilizadas.has(iud))) {
            itens.push([iud, dados.diagnostico ? 'Elegível fora da composição diagnóstica' : 'Elegível não selecionada',
                motivo]);
        }
    }
    return itens.length ? `<section><h2>Duplicatas fora da composição</h2><table>
        <thead><tr><th scope="col">IUD fictício</th><th scope="col">Classificação</th><th scope="col">Motivo ou situação</th></tr></thead>
        <tbody>${itens.map(([iud, classe, motivo]) => `<tr><th scope="row" class="iud">${escapar(iud)}</th>
        <td>${classe}</td><td>${motivo || '—'}</td></tr>`).join('')}</tbody></table></section>` : '';
}

function cenario(dados) {
    const chave = dados.codigo ?? dados.motivo ?? dados.estado;
    const titulo = titulos[chave];
    const bloqueado = dados.estado === 'FALHA';
    const composicao = dados.composicao ?? dados.diagnostico?.melhorComposicao;
    const recorte = dados.recorte;
    const pedido = dados.pedido;
    const diferenca = dados.excedente ?? dados.diagnostico?.faltaParaAlvo;
    const kpis = bloqueado ? '' : `<div class="kpis">
      <div><span>Objetivo líquido</span><strong>${reais(pedido.valorAlvoLiquido)}</strong></div>
      ${composicao ? `<div><span>${dados.diagnostico ? 'Melhor líquido admissível' : 'Líquido estimado'}</span>
      <strong>${reais(composicao.valorLiquidoEstimado)}</strong></div>
      <div><span>${dados.diagnostico ? 'Falta para o objetivo' : 'Excedente sobre o objetivo'}</span>
      <strong>${reais(diferenca)}</strong></div>` : ''}</div>`;
    return `<article><header>
      <p class="marca">Banco DUP <span>Planejamento de financiamento</span></p>
      <h1>${titulo}</h1><p>${bloqueado ? escapar(dados.mensagem) : explicacoes[chave]}</p>
      ${kpis}</header>
      ${bloqueado ? `<section><h2>Acesso à fotografia</h2>
        <p>A leitura protegida foi interrompida. A ferramenta retornou <code>${escapar(dados.codigo)}</code>.</p></section>`
        : `<p class="contexto"><strong>Fotografia de ${dataBr(dados.fotografia.dataComercial)}</strong>
         <span>${recorte.iudsSolicitados.length} solicitadas · ${recorte.quantidadeEncontrada} encontradas ·
         ${recorte.quantidadeSelecionada} selecionadas · ${recorte.quantidadeNaCarteira} na Carteira</span></p>
         <p class="premissas">Taxa mensal de ${percentual(Number(pedido.taxaDescontoMensal) * 100)} · IOF ${regimes[pedido.enquadramentoIof]}
         · Tarifa informada de ${reais(pedido.tarifa)}</p>
         ${restricoes(pedido, composicao, dados.motivo)}
         ${composicao ? detalharComposicao(composicao, pedido.concentracaoNominalMaximaPorSacado, dados.diagnostico) : ''}
         ${exclusoesDoRecorte(dados, composicao)}`}
      <footer>Dados fictícios · Simulação histórica limitada aos IUDs consultados · Sem aprovação de crédito</footer></article>`;
}

const css = `
  * { box-sizing: border-box; } body { margin: 0; background: #edf2f5; color: #173041; font: 16px/1.45 'Segoe UI', sans-serif; }
  main { max-width: 1360px; margin: 0 auto; padding: 26px 36px; }
  article { background: #fff; border: 1px solid #ccd8de; border-radius: 16px; overflow: hidden; margin-block-end: 24px; }
  header { padding: 25px 32px 22px; background: #122b3d; color: #fff; }
  .marca { color: #90e2d1; font-weight: 700; } .marca span { margin-left: 16px; font-weight: 500; color: #c8d9e3; }
  h1 { font-size: 39px; line-height: 1.1; margin: 10px 0; letter-spacing: -.025em; }
  h2 { font-size: 19px; margin: 0 0 6px; } p { margin: 3px 0; }
  header > p:last-of-type { color: #deebf1; }
  .kpis { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 16px; }
  .kpis div { min-width: 218px; padding: 8px 14px; border-radius: 8px; background: #244353; }
  .kpis span, .kpis strong { display: block; } .kpis strong { color: #90e2d1; font-size: 26px; }
  section { margin: 11px 32px 0; min-width: 0; }
  .contexto, .premissas { margin: 12px 32px 0; } .contexto span { margin-left: 16px; }
  .premissas { margin-top: 3px; color: #486275; }
  .duas-colunas { display: grid; grid-template-columns: 1fr 1.4fr; margin: 0 32px; gap: 20px; }
  .duas-colunas section { margin: 12px 0 0; padding: 12px 15px; border: 1px solid #dce5e9; border-radius: 8px; }
  table { width: 100%; border-collapse: collapse; text-align: left; font-variant-numeric: tabular-nums; }
  thead { background: #eaf2f6; } th, td { padding: 5px 9px; border-bottom: 1px solid #dce5e9; }
  tbody th { font-weight: 550; } .iud { font: 14px Consolas, monospace; }
  dl, dd { margin: 0; } dl > div, .legenda { display: flex; justify-content: space-between; gap: 12px; }
  dl > div { padding: 2px 0; } .total { border-top: 1px solid #dce5e9; font-weight: 700; }
  .nota, footer { color: #486275; font-size: 14px; } .barras { list-style: none; padding: 0; margin: 6px 0 0; }
  .barras li + li { margin-top: 6px; } .trilho { position: relative; background: #edf2f5; height: 8px; border-radius: 4px; }
  .barra { height: 100%; border-radius: 4px; background: #187969; }
  .teto { position: absolute; top: -2px; height: 12px; width: 2px; background: #993d1d; }
  footer { border-top: 1px solid #dce5e9; margin: 12px 32px 0; padding: 8px 0; }
  nav ul { display: flex; flex-wrap: wrap; gap: 10px 24px; padding-left: 20px; }
  a { color: #155e53; } :focus-visible { outline: 2px solid #187969; }
  @media (max-width: 850px) {
    main { padding: 12px; } header { padding: 20px; } h1 { font-size: 31px; }
    .duas-colunas { grid-template-columns: 1fr; } section { overflow-x: auto; }
    .contexto span { display: block; margin: 0; }
  }
`;

function pagina(titulo, corpo) {
    return `<!doctype html><html lang="pt-BR"><meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>${titulo} · Banco DUP</title><style>${css}</style><main>${corpo}</main></html>\n`;
}

const relatorios = Object.entries(cenarios).map(([nome, [estado, motivo, altura]]) => {
    const dados = JSON.parse(readFileSync(join(diretorioJson, 'planejamento-' + nome + '.json'), 'utf8'));
    assert.equal(dados.estado, estado, nome);
    assert.equal(dados.motivo ?? dados.codigo ?? null, motivo, nome);
    return { nome, titulo: titulos[motivo ?? estado], corpo: cenario(dados), altura };
});
mkdirSync(diretorioHtml, { recursive: true });
writeFileSync(join(diretorioHtml, 'index.html'), pagina('Evidências de planejamento', `<nav aria-label="Cenários"><ul>
    ${relatorios.map(({nome, titulo}) => `<li><a href="#${nome}">${titulo}</a></li>`).join('')}</ul></nav>
    ${relatorios.map(({nome, corpo}) => `<div id="${nome}">${corpo}</div>`).join('')}`));
for (const {nome, titulo, corpo, altura} of relatorios) {
    const html = resolve(diretorioHtml, nome + '.html');
    writeFileSync(html, pagina(titulo, corpo));
    if (!navegador) continue;
    const png = resolve(diretorioHtml, nome + '.png');
    const captura = spawnSync(navegador, [
        '--headless', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--disable-background-networking',
        '--force-device-scale-factor=1', '--window-size=1440,' + altura,
        '--user-data-dir=' + resolve(diretorioHtml, 'perfil-captura'), '--screenshot=' + png, pathToFileURL(html).href,
    ], { encoding: 'utf8', timeout: 30000, windowsHide: true });
    assert.ifError(captura.error);
    assert.equal(captura.status, 0, captura.stderr);
    const imagem = readFileSync(png);
    assert.equal(imagem.subarray(12, 16).toString(), 'IHDR', nome);
    assert.equal(imagem.readUInt32BE(16), 1440, nome);
    assert.equal(imagem.readUInt32BE(20), altura, nome);
}
