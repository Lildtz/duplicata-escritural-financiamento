import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { access, readFile, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { setTimeout as pausa } from 'node:timers/promises';

const [diretorio, origem, chaveTls, iudsCsv, liquido, origemAgente, chaveAgente, pedido] = process.argv.slice(2);
const chrome = process.env.INTENCAO_CHROME;
const senha = process.env.INTENCAO_FIXTURE_SENHA;
const senhaAgente = process.env.CONVERSA_FIXTURE_SENHA;
assert(chrome && senha && diretorio && /^https:\/\/127\.0\.0\.1:\d+$/.test(origem) && /^[A-Za-z0-9+/]{43}=$/.test(chaveTls),
    'Execute a captura pela fixture vertical, com INTENCAO_CHROME definido.');
if (origemAgente) {
    assert(/^https:\/\/127\.0\.0\.1:\d+$/.test(origemAgente) && origemAgente !== origem
        && /^[A-Za-z0-9+/]{43}=$/.test(chaveAgente) && senhaAgente && pedido);
}

const processo = spawn(chrome, [
    '--headless', '--no-first-run', '--no-default-browser-check', '--disable-background-networking',
    '--remote-debugging-port=0', '--remote-debugging-address=127.0.0.1',
    '--user-data-dir=' + join(diretorio, 'chrome'),
    '--ignore-certificate-errors-spki-list=' + [chaveTls, chaveAgente].filter(Boolean).join(','),
    'about:blank',
], { stdio: 'ignore', windowsHide: true, env: {
    ...process.env, INTENCAO_FIXTURE_SENHA: '', CONVERSA_FIXTURE_SENHA: '',
} });
const encerrado = once(processo, 'exit');
let socket;

async function esperar(descricao, conferir) {
    let ultimaFalha;
    const fim = Date.now() + 35_000;
    while (Date.now() < fim && processo.exitCode === null) {
        try {
            const valor = await conferir();
            if (valor) return valor;
        } catch (falha) {
            ultimaFalha = falha;
        }
        await pausa(100);
    }
    throw new Error('Tempo esgotado: ' + descricao, { cause: ultimaFalha });
}

async function sinalizar(etapa, autorizacao) {
    await writeFile(join(diretorio, etapa), '');
    await esperar(autorizacao, async () => {
        await access(join(diretorio, autorizacao));
        return true;
    });
}

try {
    const porta = await esperar('porta do navegador', async () =>
        (await readFile(join(diretorio, 'chrome', 'DevToolsActivePort'), 'utf8')).split('\n')[0]);
    const alvo = await esperar('aba do navegador', async () => {
        const resultado = await fetch('http://127.0.0.1:' + porta + '/json/list', { signal: AbortSignal.timeout(2000) });
        return (await resultado.json()).find(item => item.type === 'page');
    });
    socket = new WebSocket(alvo.webSocketDebuggerUrl);
    await once(socket, 'open');

    let sequencia = 0;
    const pendentes = new Map();
    socket.addEventListener('message', evento => {
        const resposta = JSON.parse(evento.data);
        const promessa = pendentes.get(resposta.id);
        if (promessa) {
            pendentes.delete(resposta.id);
            clearTimeout(promessa.timer);
            if (resposta.error) promessa.reject(new Error(resposta.error.message));
            else promessa.resolve(resposta.result);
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
        const resultado = await cdp('Runtime.evaluate', {
            expression: '(' + funcao + ')(...' + JSON.stringify(argumentos) + ')',
            returnByValue: true,
        });
        if (resultado.exceptionDetails) throw new Error('Não foi possível interagir com a página da fixture.');
        return resultado.result.value;
    }

    const navegar = caminho => cdp('Page.navigate', { url: origem + caminho });
    async function h1(titulo, baseEsperada = origem) {
        try {
            await esperar(titulo, () => pagina((esperado, base) =>
                location.origin === base && document.readyState === 'complete'
                && document.querySelector('h1')?.textContent === esperado && document.styleSheets.length === 1,
            titulo, baseEsperada));
        } catch (falha) {
            const paginaAtual = await pagina(() => ({
                rota: location.pathname, titulo: document.querySelector('h1')?.textContent,
                status: performance.getEntriesByType('navigation')[0]?.responseStatus,
            }));
            throw new Error('Página esperada: ' + titulo + '. Página atual: ' + JSON.stringify(paginaAtual), { cause: falha });
        }
    }
    const dimensoes = (width, height) => cdp('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false });
    async function capturar(nome) {
        const { data } = await cdp('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
        await writeFile(join(diretorio, nome + '.png'), Buffer.from(data, 'base64'));
    }

    async function preencher() {
        await pagina(campos => {
            for (const [chave, valor] of Object.entries(campos)) {
                document.querySelector('form[action="/intencoes/preparar"] [name="' + chave + '"]').value = valor;
            }
        }, {
            agenda: 'Carteira-piloto', iuds: iudsCsv.split(',').join('\n'), meta: '18500,00',
            taxa: '1,35', regime: 'REGIME_GERAL_PJ', tarifa: '20,00', concentracao: '65', prazo: '30',
        });
    }

    const preparar = () => pagina(() => document.querySelector('form[action="/intencoes/preparar"] button').click());
    const confirmar = () => pagina(() => document.querySelector('#confirmar button').click());
    await dimensoes(1440, origemAgente ? 1100 : 900);
    async function autenticar(usuario, credencial) {
        await pagina((usuario, senhaFixture) => {
            document.querySelector('[name=username]').value = usuario;
            document.querySelector('[name=password]').value = senhaFixture;
            document.querySelector('button[type=submit]').click();
        }, usuario, credencial);
    }
    async function entrar() {
        await h1('Registro de intenção');
        await autenticar('analista', senha);
        await h1('Preparar composição');
    }

    async function planejarNoAgente(primeiraVez) {
        await cdp('Page.navigate', { url: origemAgente + '/conversa' });
        if (primeiraVez) {
            await esperar('Login próprio do Agente', () => pagina(base =>
                location.origin === base && location.pathname === '/conversa/entrar' && !!document.querySelector('[name=password]'),
            origemAgente));
            await autenticar('operador-conversa', senhaAgente);
        }
        await h1('Agente de Financiamento', origemAgente);
        await esperar('Conversa autenticada', () => pagina(() => !!document.querySelector('#pedido')));
        await pagina(texto => {
            const entrada = document.querySelector('#pedido');
            entrada.value = texto;
            entrada.form.requestSubmit();
        }, pedido);
        await esperar('Revisão do planejamento', () => pagina(() =>
            document.querySelector('#titulo-revisao')?.textContent === 'Planejar financiamento'));
        assert(await pagina(() => !document.querySelector('#abrir-intencoes')));
        if (primeiraVez) await capturar('pedido-conversacional');
        await pagina(() => document.querySelector('.revisao button[type=submit]').click());
        await esperar('Meta atingida no recorte', () => pagina(() =>
            document.querySelector('#titulo-resultado')?.textContent.includes('Meta atingida no recorte')));
        assert(await pagina((destino, valor) => {
            const link = document.querySelector('#abrir-intencoes');
            return link?.getAttribute('href') === destino && link.referrerPolicy === 'no-referrer'
                && document.querySelector('.resultado').textContent.includes(valor)
                && document.querySelector('.contexto').textContent.includes('Modelo de IA simulado');
        }, origem + '/intencoes', liquido));
        if (primeiraVez) {
            await capturar('planejamento-conversacional');
            await sinalizar('planejada', 'planejada-ok');
        }
        await pagina(() => document.querySelector('#abrir-intencoes').click());
        await h1('Registro de intenção');
        assert(await pagina(() => location.pathname === '/intencoes/entrar'
            && !location.search && !location.hash && !document.referrer));
        if (primeiraVez) {
            await capturar('login-banco');
            await sinalizar('chegada', 'chegada-ok');
        }
    }

    if (origemAgente) {
        await planejarNoAgente(true);
    } else {
        await navegar('/intencoes/entrar');
    }
    await entrar();
    if (origemAgente) {
        assert(await pagina(() => {
            const formulario = document.querySelector('form[action="/intencoes/preparar"]');
            return !formulario.elements.iuds.value && !formulario.elements.meta.value;
        }));
    }
    await dimensoes(390, 844);
    assert(await pagina(() => document.documentElement.scrollWidth <= innerWidth), 'Preparação responsiva em 390 px.');
    await dimensoes(1440, origemAgente ? 1100 : 900);
    await preencher();
    await capturar('preparacao');
    await preparar();
    await h1('Revisar composição');
    assert(await pagina(valor => document.querySelector('#liquido').textContent.includes(valor)
        && document.querySelectorAll('tbody tr').length === 2 && !document.querySelector('#protocolo'), liquido));
    assert(await pagina(() => document.querySelector('#confirmar button').textContent.includes('Registrar interesse no financiamento')
        && document.querySelector('.aviso').textContent.includes(
            'O registro de interesse não representa contratação, aprovação de crédito, reserva de Duplicatas ou liberação de recursos.')));
    const confirmacao = await pagina(() => [...new FormData(document.querySelector('#confirmar')).entries()]);
    const referencia = await pagina(() => document.querySelector('#referencia-revisao').textContent);
    assert.equal(referencia, new Map(confirmacao).get('revisao'));
    await sinalizar('revisao', 'revisao-ok');
    await capturar('revisao');
    await confirmar();
    await h1('Interesse no financiamento registrado');
    const recibo = await pagina(() => [document.querySelector('#protocolo').textContent,
        document.querySelector('#registrada-em').textContent]);
    assert.equal(recibo[0], new Map(confirmacao).get('revisao'));
    await capturar('confirmada');
    await sinalizar('registro', 'registro-ok');

    await pagina(campos => {
        const formulario = document.createElement('form');
        formulario.method = 'post';
        formulario.action = '/intencoes/confirmar';
        for (const [nome, valor] of campos) {
            const entrada = document.createElement('input');
            entrada.type = 'hidden';
            entrada.name = nome;
            entrada.value = valor;
            formulario.append(entrada);
        }
        document.body.append(formulario);
        formulario.requestSubmit();
    }, confirmacao);
    await h1('Interesse no financiamento já registrado');
    assert.deepEqual(await pagina(() => [document.querySelector('#protocolo').textContent,
        document.querySelector('#registrada-em').textContent]), recibo);
    await capturar('duplicidade');
    await sinalizar('replay', 'replay-ok');

    await pagina(() => document.querySelector('form[action="/intencoes/sair"] button').click());
    await entrar();
    await pagina(() => document.querySelector('a[href="/intencoes/recuperar"]').click());
    await h1('Recuperar protocolo');
    await pagina((agenda, id) => {
        const formulario = document.querySelector('form[action="/intencoes/recuperar"]');
        formulario.elements.agenda.value = agenda;
        formulario.elements.revisao.value = id;
        formulario.requestSubmit();
    }, new Map(confirmacao).get('agenda'), referencia);
    await h1('Protocolo recuperado');
    assert.deepEqual(await pagina(() => [document.querySelector('#protocolo').textContent,
        document.querySelector('#registrada-em').textContent]), recibo);
    await capturar('recuperacao');
    await sinalizar('recuperacao', 'recuperacao-ok');

    if (origemAgente) {
        await pagina(() => document.querySelector('form[action="/intencoes/sair"] button').click());
        await h1('Registro de intenção');
        await planejarNoAgente(false);
        await entrar();
    } else {
        await navegar('/intencoes');
    }
    await h1('Preparar composição');
    await preencher();
    await preparar();
    await h1('Revisar composição');
    assert.notEqual(await pagina(() => document.querySelector('#confirmar [name=revisao]').value), recibo[0]);
    if (origemAgente) await capturar('revisao-antes-opt-out');
    await sinalizar('revogar', 'revogado');
    await confirmar();
    await h1('Agenda indisponível para esta solicitação');
    assert(await pagina(() => !document.querySelector('#protocolo, #liquido, #confirmar')));
    await capturar('bloqueio');
} finally {
    if (socket?.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ id: 0, method: 'Browser.close' }));
        await Promise.race([encerrado, pausa(3000)]);
        socket.close();
    }
    if (processo.exitCode === null) processo.kill();
}
