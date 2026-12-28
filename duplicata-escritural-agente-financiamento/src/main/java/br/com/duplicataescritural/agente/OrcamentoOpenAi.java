package br.com.duplicataescritural.agente;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

import com.openai.models.responses.ResponseUsage;

final class OrcamentoOpenAi {
    static final String MODELO = "gpt-6-luna";
    static final int MAX_ENTRADA = 3072;
    private static final int MAX_CHAMADAS = 4;
    private static final long TETO_NANODOLARES = 4_000_000;
    private static final int PRECO_ENTRADA = 125;
    private static final int PRECO_SAIDA = 500;
    private static final long RESERVA_SAIDA = custoNanodolares(0, JornadaSimulacao.MAX_TOKENS);

    private final Set<String> impressoesDosCasos = new HashSet<>();
    private final byte[] salDaExecucao = new byte[32];
    private int contagens;
    private int geracoes;
    private int entrada;
    private int saida;
    private long saldo;
    private boolean emCurso;
    private boolean encerrado;

    OrcamentoOpenAi() {
        this(MAX_CHAMADAS, MAX_CHAMADAS * MAX_ENTRADA, MAX_CHAMADAS * JornadaSimulacao.MAX_TOKENS, TETO_NANODOLARES);
    }

    OrcamentoOpenAi(int chamadas, int entrada, int saida, long saldo) {
        new SecureRandom().nextBytes(salDaExecucao);
        this.contagens = Math.min(chamadas, MAX_CHAMADAS);
        this.geracoes = contagens;
        this.entrada = Math.min(entrada, MAX_CHAMADAS * MAX_ENTRADA);
        this.saida = Math.min(saida, MAX_CHAMADAS * JornadaSimulacao.MAX_TOKENS);
        this.saldo = Math.min(saldo, TETO_NANODOLARES);
    }

    synchronized void iniciarContagem(String pedido) {
        if (encerrado || emCurso || contagens <= 0 || geracoes <= 0 || entrada <= 0
                || saida < JornadaSimulacao.MAX_TOKENS || saldo < RESERVA_SAIDA + PRECO_ENTRADA
                || !impressoesDosCasos.add(impressao(pedido))) {
            throw new IllegalStateException("Caso repetido ou orçamento OpenAI insuficiente.");
        }
        contagens--;
        emCurso = true;
    }

    private String impressao(String pedido) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(salDaExecucao);
            return HexFormat.of().formatHex(digest.digest(pedido.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Deduplicação do orçamento indisponível.", falha);
        }
    }

    synchronized void reservarGeracao(long tokens) {
        if (!emCurso || encerrado || geracoes <= 0 || tokens <= 0 || tokens > MAX_ENTRADA || tokens > entrada) {
            throw new IllegalStateException("Contagem OpenAI inconclusiva ou acima do orçamento.");
        }
        long custo = custoNanodolares(tokens, JornadaSimulacao.MAX_TOKENS);
        if (saida < JornadaSimulacao.MAX_TOKENS || custo > saldo) {
            throw new IllegalStateException("Orçamento OpenAI insuficiente para a geração.");
        }
        geracoes--;
        entrada -= (int) tokens;
        saida -= JornadaSimulacao.MAX_TOKENS;
        saldo -= custo;
    }

    synchronized void conferir(ResponseUsage uso, long tokensContados) {
        long tokensSaida = uso.outputTokens();
        if (uso.inputTokens() != tokensContados || tokensSaida < 0 || tokensSaida > JornadaSimulacao.MAX_TOKENS
                || uso.totalTokens() != tokensContados + tokensSaida) {
            throw new IllegalStateException("Uso OpenAI divergente da reserva.");
        }
    }

    synchronized void concluir() {
        emCurso = false;
    }

    synchronized void encerrar() {
        encerrado = true;
    }

    static long custoNanodolares(long tokensEntrada, long tokensSaida) {
        return tokensEntrada * PRECO_ENTRADA + tokensSaida * PRECO_SAIDA;
    }
}
