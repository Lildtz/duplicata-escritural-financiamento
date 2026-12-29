import { readFileSync, writeFileSync } from 'node:fs';

const [entrada, saida] = process.argv.slice(2);
const cenarios = JSON.parse(readFileSync(entrada, 'utf8'));
const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
const escapar = texto => String(texto).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');

const cartoes = cenarios.map(({ pedido, operacao, decisao, resultado, liquido, premissas }) => {
  const dados = premissas ? [
    `Agenda ${premissas.referenciaAgenda} · ${premissas.iuds.length} duplicata(s)`,
    `Taxa de ${Number(premissas.taxaDescontoMensal) * 100}% ao mês · Tarifa de ${moeda.format(premissas.tarifa)}`,
    ...(premissas.valorAlvoLiquido ? [
      `Meta de ${moeda.format(premissas.valorAlvoLiquido)} · Concentração de até ${premissas.concentracaoNominalMaximaPorSacado}%`,
    ] : []),
  ] : [];
  const estado = decisao === 'Confirmada' ? 'confirmada' : 'interrompida';
  return `<article><p class="decisao ${estado}">${escapar(decisao)}</p><h2>${escapar(operacao)}</h2>
    <p class="pedido">“${escapar(pedido)}”</p>${dados.map(linha => `<p>${escapar(linha)}</p>`).join('')}
    <p class="resultado">${escapar(resultado)}${liquido === undefined ? '' : ` · ${moeda.format(liquido)}`}</p></article>`;
}).join('');

writeFileSync(saida, `<!doctype html><html lang="pt-BR"><meta charset="utf-8">
<title>Seleção de ferramentas financeiras — Banco DUP</title>
<style>
:root{color:#172c36;background:#edf2f1;font:18px system-ui,sans-serif}
body{margin:0 auto;max-width:1240px;padding:32px 40px}
h1{font-size:40px;line-height:1.1;margin:8px 0 12px} h2{font-size:24px;margin:8px 0}
header p{color:#405862;margin:0 0 22px} main{display:grid;grid-template-columns:1fr 1fr;gap:14px}
article{background:white;border:1px solid #c8d6d3;border-radius:12px;padding:16px 22px}
p{margin:5px 0} .pedido{margin:8px 0 12px;color:#405862} .resultado{font-weight:650;margin-top:12px}
.decisao{font-size:16px;font-weight:700} .confirmada{color:#18624d} .interrompida{color:#8b4024}
footer{color:#405862;margin-top:16px;font-size:16px}
@media(max-width:760px){main{grid-template-columns:1fr}body{padding:16px}}
</style>
<header><h1>Seleção de ferramentas financeiras</h1>
<p>Banco DUP · Resumos dos pedidos fictícios · Modelo e RDE simulados · Transporte MCP HTTPS</p></header>
<main>${cartoes}</main><footer>Os resultados confirmados coincidiram com os modos explícitos para a mesma fotografia e as mesmas premissas.</footer>
</html>`);
