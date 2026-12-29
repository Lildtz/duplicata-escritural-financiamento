import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const [entrada, saida, chrome] = process.argv.slice(2);
const largura = 1080;
const cenarios = {
  'simulacao-calculada': 620,
  'simulacao-sem-liquido': 620,
  'planejamento-insuficiente': 820,
  'consulta-bloqueada': 340,
};
const escapar = texto => texto.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');

mkdirSync(saida, { recursive: true });
for (const [cenario, altura] of Object.entries(cenarios)) {
  const [titulo, ...linhas] = readFileSync(resolve(entrada, cenario + '.txt'), 'utf8').trim().split(/\r?\n/);
  const separador = titulo.indexOf(' — ');
  const operacao = separador < 0 ? '' : titulo.slice(0, separador);
  const desfecho = separador < 0 ? titulo : titulo.slice(separador + 3);
  const contexto = linhas.filter(linha => /^(Fotografia|Simulação histórica)/.test(linha));
  const detalhes = linhas.filter(linha => !contexto.includes(linha));
  const leitura = detalhes.map(linha => {
    const separador = linha.indexOf(': ');
    if (separador < 0) return `<p>${escapar(linha)}</p>`;
    const rotulo = linha.slice(0, separador);
    const destaque = /^(Meta de líquido|Melhor líquido admissível|Falta para a meta|Motivo)/.test(rotulo);
    return `<p${destaque ? ' class="destaque"' : ''}><strong>${escapar(rotulo)}</strong> ${escapar(linha.slice(separador + 2))}</p>`;
  }).join('\n');
  const html = resolve(saida, cenario + '.html');
  writeFileSync(html, `<!doctype html><html lang="pt-BR"><meta charset="utf-8">
<title>${escapar(desfecho)} · Banco DUP</title>
<style>
* { box-sizing: border-box }
body { margin: 0; padding: 36px; background: #ecf2ef; color: #183237; font: 18px/1.45 'Segoe UI', sans-serif }
main { max-width: 1008px; margin: auto; border: 1px solid #b6c8c2; border-radius: 14px; overflow: hidden; background: white }
header { background: #163d3a; color: white; padding: 24px 32px }
.identidade { display: flex; justify-content: space-between; color: #dbede6; font-size: 16px; margin: 0 0 18px }
.operacao { color: #dbede6; font-weight: 600; margin: 0 }
h1 { font-size: 39px; line-height: 1.15; margin: 3px 0 0 }
section { padding: 14px 32px }
section p { padding: 4px 0; margin: 0 }
strong { margin-right: 10px }
.destaque { color: #194c3f; font-size: 21px }
footer { padding: 13px 32px; background: #f5f8f6; border-top: 1px solid #d7e2de; font-size: 16px }
footer p { margin: 0 }
</style>
<main><header><p class="identidade"><strong>Banco DUP</strong><span>Dados fictícios</span></p>
${operacao ? `<p class="operacao">${escapar(operacao)}</p>` : ''}<h1>${escapar(desfecho)}</h1></header>
<section aria-label="Leitura do resultado">${leitura}</section>
${contexto.length ? `<footer>${contexto.map(linha => `<p>${escapar(linha)}</p>`).join('')}</footer>` : ''}</main>`);

  const png = resolve(saida, cenario + '.png');
  const captura = spawnSync(chrome, [
    '--headless', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--disable-background-networking',
    '--force-device-scale-factor=1', `--window-size=${largura},${altura}`,
    '--user-data-dir=' + resolve(saida, 'perfil-captura'), '--screenshot=' + png, pathToFileURL(html).href,
  ], { encoding: 'utf8', timeout: 30000, windowsHide: true });
  assert.ifError(captura.error);
  assert.equal(captura.status, 0, captura.stderr);
  const imagem = readFileSync(png);
  assert.equal(imagem.subarray(12, 16).toString(), 'IHDR', cenario);
  assert.equal(imagem.readUInt32BE(16), largura, cenario);
  assert.equal(imagem.readUInt32BE(20), altura, cenario);
}
