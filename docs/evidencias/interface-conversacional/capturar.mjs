import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { readFile, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { setTimeout as pausa } from 'node:timers/promises';

const [diretorio, origem, chaveTls, simulacao, planejamento, incompleto, bloqueado, liquido,
    ajuste, liquidoComNovaTaxa] = process.argv.slice(2);
const chrome = process.env.CONVERSA_CHROME;
const senha = process.env.CONVERSA_FIXTURE_SENHA;
assert(chrome && senha && diretorio && /^https:\/\/127\.0\.0\.1:\d+$/.test(origem) && /^[A-Za-z0-9+/]{43}=$/.test(chaveTls),
    'Execute a captura pela fixture HTTPS.');
const processo = spawn(chrome, [
    '--headless', '--no-first-run', '--no-default-browser-check', '--disable-background-networking',
    '--remote-debugging-port=0', '--remote-debugging-address=127.0.0.1',
    '--user-data-dir=' + join(diretorio, 'chrome'),
    '--ignore-certificate-errors-spki-list=' + chaveTls,
    'about:blank',
], { stdio: 'ignore', windowsHide: true, env: { ...process.env, CONVERSA_FIXTURE_SENHA: '' } });
const encerrado = once(processo, 'exit');
let socket;

async function esperar(descricao, conferir) {
    const fim = Date.now() + 12_000;
    while (Date.now() < fim && processo.exitCode === null) {
        try {
            const valor = await conferir();
            if (valor) return valor;
        } catch {
            // O Chrome ainda pode estar iniciando ou trocando de documento.
        }
        await pausa(100);
    }
    throw new Error('Tempo esgotado: ' + descricao);
}

try {
    const porta = await esperar('porta do Chrome', async () =>
        (await readFile(join(diretorio, 'chrome', 'DevToolsActivePort'), 'utf8')).split('\n')[0]);
    const alvo = await esperar('aba da fixture', async () => {
        const resposta = await fetch('http://127.0.0.1:' + porta + '/json/list', { signal: AbortSignal.timeout(2000) });
        return (await resposta.json()).find(item => item.type === 'page');
    });
    socket = new WebSocket(alvo.webSocketDebuggerUrl);
    await once(socket, 'open');
    let sequencia = 0;
    const pendentes = new Map();
    socket.addEventListener('message', ({ data }) => {
        const mensagem = JSON.parse(data);
        const promessa = pendentes.get(mensagem.id);
        if (promessa) {
            pendentes.delete(mensagem.id);
            clearTimeout(promessa.timer);
            if (mensagem.error) promessa.reject(new Error(mensagem.error.message));
            else promessa.resolve(mensagem.result);
        }
    });
    function cdp(method, params = {}) {
        return new Promise((resolve, reject) => {
            const id = ++sequencia;
            const timer = setTimeout(() => {
                pendentes.delete(id);
                reject(new Error('Tempo esgotado no navegador: ' + method));
            }, 5000);
            pendentes.set(id, { resolve, reject, timer });
            socket.send(JSON.stringify({ id, method, params }));
        });
    }

    async function pagina(funcao, ...argumentos) {
        const resposta = await cdp('Runtime.evaluate', {
            expression: '(' + funcao + ')(...' + JSON.stringify(argumentos) + ')',
            returnByValue: true,
        });
        assert(!resposta.exceptionDetails, 'Falha de interação com a página.');
        return resposta.result.value;
    }

    async function texto(seletor, esperado) {
        await esperar(esperado, () => pagina((sel, valor, base) =>
            location.origin === base && document.readyState === 'complete'
            && document.querySelector(sel)?.textContent.includes(valor), seletor, esperado, origem));
    }

    async function dimensoes(width, height) {
        await cdp('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false });
    }

    async function capturar(arquivo) {
        assert(await pagina(() => !!document.styleSheets[0]?.cssRules.length));
        assert(await pagina(() => document.querySelector('.contexto')?.textContent.includes('Modelo de IA simulado')));
        const { data } = await cdp('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
        await writeFile(join(diretorio, arquivo + '.png'), Buffer.from(data, 'base64'));
    }

    async function pedir(pedido) {
        await pagina(textoPedido => {
            document.querySelector('#pedido').value = textoPedido;
            document.querySelector('.compositor button').click();
        }, pedido);
    }

    async function decidir(alvo) {
        await pagina(botao => document.querySelector(botao).click(), alvo);
    }

    await dimensoes(1440, 1000);
    await cdp('Page.navigate', { url: origem + '/conversa/entrar' });
    await texto('h1', 'Agente de Financiamento');
    await pagina(senhaFixture => {
        document.querySelector('#usuario').value = 'analista-web';
        document.querySelector('#senha').value = senhaFixture;
        document.querySelector('main button').click();
    }, senha);
    await texto('#titulo-conversa', 'Conversa');
    await dimensoes(390, 844);
    assert(await pagina(() => document.documentElement.scrollWidth <= innerWidth));
    await dimensoes(1440, 1000);
    await pagina(pedido => { document.querySelector('#pedido').value = pedido; }, simulacao);
    await capturar('conversa');

    await pedir(simulacao);
    await texto('#titulo-revisao', 'Simular desconto');
    assert(await pagina((pedido) => document.querySelector('.texto-pedido').textContent === pedido, simulacao));
    await texto('.premissas', 'Regime geral PJ');
    await texto('.premissas', 'R$ 10,00');
    await dimensoes(390, 844);
    assert(await pagina(() => document.documentElement.scrollWidth <= innerWidth));
    await dimensoes(1440, 1000);
    await capturar('revisao-simulacao');
    await decidir('.acoes button:first-of-type');
    const brl = Number(liquido).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    await texto('#titulo-resultado', 'Líquido estimado de R$ ' + brl);
    await texto('.resultado', 'Fotografia da Agenda em 10/06/2026');
    await capturar('simulacao');

    await texto('#retomar', 'Retomar simulação');
    await pagina(pedido => { document.querySelector('#pedido').value = pedido; }, ajuste);
    await capturar('retomada-contexto');
    await decidir('#retomar');
    await texto('#titulo-revisao', 'Simular desconto');
    await texto('.texto-pedido', ajuste);
    await texto('.premissas', '1%');
    assert(await pagina(() => document.querySelectorAll('.reaproveitada').length === 4
        && !document.querySelector('#titulo-resultado')));
    await capturar('retomada-revisao');
    await decidir('.acoes button:first-of-type');
    const brlRetomado = Number(liquidoComNovaTaxa).toLocaleString('pt-BR',
        { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    assert.notEqual(brl, brlRetomado);
    await texto('#titulo-resultado', 'Líquido estimado de R$ ' + brlRetomado);
    await texto('.resposta', 'Taxa mensal confirmada · 1%');
    await texto('.resultado', 'Fotografia da Agenda em 10/06/2026');
    await capturar('retomada-resultado');

    await pedir(planejamento);
    await texto('#titulo-revisao', 'Planejar financiamento');
    await texto('.premissas', 'R$ 380,00');
    await texto('.premissas', '60% do nominal');
    await texto('.premissas', '30 dias corridos');
    await capturar('revisao-planejamento');
    await decidir('.acoes button:first-of-type');
    await texto('#titulo-resultado', 'Meta atingida no recorte');
    await texto('.resultado', 'Líquido estimado: R$ 387,50');
    assert(await pagina(() => document.querySelectorAll('.iuds li').length === 3));
    await capturar('planejamento');

    await pedir(incompleto);
    await texto('#titulo-aviso', 'Preciso de mais informações');
    assert(await pagina(() => !document.querySelector('.revisao .acoes')));
    await capturar('esclarecimento');

    await pedir(simulacao);
    await texto('#titulo-revisao', 'Simular desconto');
    await decidir('.acoes .secundario');
    await texto('#titulo-aviso', 'Consulta cancelada');
    await capturar('cancelamento');

    await pedir(bloqueado);
    await texto('#titulo-revisao', 'Simular desconto');
    await decidir('.acoes button:first-of-type');
    await texto('.resultado', 'Agenda indisponível para esta solicitação.');
    assert(await pagina(() => !document.querySelector('.premissas, .iuds, .revisao .acoes, #retomar')));
    await capturar('bloqueio');
} finally {
    socket?.close();
    if (processo.exitCode === null) {
        processo.kill();
        await encerrado;
    }
}
