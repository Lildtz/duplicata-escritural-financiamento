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
    static final int MAX_ENTRADA = 3072;
    static final long TETO_PADRAO_NANODOLARES = 50_000_000;
    static final String MODELO = Tarifa.LUNA.modelo();

    private final Tarifa tarifa;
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
        this(Tarifa.LUNA);
    }

    private OrcamentoOpenAi(Tarifa tarifa) {
        this(tarifa, (int) (TETO_PADRAO_NANODOLARES / tarifa.reservaMaxima(1)));
    }

    static OrcamentoOpenAi paraCli(String modelo, boolean automatico) {
        if (Tarifa.LUNA.modelo().equals(modelo)) {
            return new OrcamentoOpenAi(Tarifa.LUNA);
        }
        if (Tarifa.TERRA.modelo().equals(modelo)) {
            if (!automatico) {
                throw new IllegalArgumentException("O modelo Terra está disponível exclusivamente no modo --auto.");
            }
            return new OrcamentoOpenAi(Tarifa.TERRA);
        }
        throw new IllegalArgumentException("Modelo OpenAI fora do perfil do piloto.");
    }

    OrcamentoOpenAi(int chamadas) {
        this(Tarifa.LUNA, chamadas);
    }

    OrcamentoOpenAi(Tarifa tarifa, int chamadas) {
        this(tarifa, chamadas, TETO_PADRAO_NANODOLARES);
    }

    static OrcamentoOpenAi paraComplementoTerra(int chamadas) {
        if (chamadas > 29) {
            throw new IllegalArgumentException("Complemento Terra fora da cobertura autorizada.");
        }
        return new OrcamentoOpenAi(Tarifa.TERRA, chamadas, 259_840_000);
    }

    private OrcamentoOpenAi(Tarifa tarifa, int chamadas, long teto) {
        this(tarifa, chamadas, Math.multiplyExact(chamadas, MAX_ENTRADA),
                Math.multiplyExact(chamadas, JornadaSimulacao.MAX_TOKENS), Math.min(tarifa.reservaMaxima(chamadas), teto));
        if (chamadas < 1 || tarifa.reservaMaxima(chamadas) > teto) {
            throw new IllegalArgumentException("Roteiro OpenAI fora do teto monetário.");
        }
    }

    OrcamentoOpenAi(int chamadas, int entrada, int saida, long saldo) {
        this(Tarifa.LUNA, chamadas, entrada, saida, Math.min(saldo, TETO_PADRAO_NANODOLARES));
    }

    private OrcamentoOpenAi(Tarifa tarifa, int chamadas, int entrada, int saida, long saldo) {
        new SecureRandom().nextBytes(salDaExecucao);
        this.tarifa = tarifa;
        this.contagens = chamadas;
        this.geracoes = contagens;
        this.entrada = entrada;
        this.saida = saida;
        this.saldo = saldo;
    }

    synchronized void iniciarContagem(String entradaContada) {
        if (encerrado || emCurso || contagens <= 0 || geracoes <= 0 || entrada <= 0
                || saida < JornadaSimulacao.MAX_TOKENS || saldo < tarifa.custoNanodolares(1, JornadaSimulacao.MAX_TOKENS)
                || !impressoesDosCasos.add(impressao(entradaContada))) {
            throw new IllegalStateException("Caso repetido ou orçamento OpenAI insuficiente.");
        }
        contagens--;
        emCurso = true;
    }

    private String impressao(String entradaContada) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(salDaExecucao);
            return HexFormat.of().formatHex(digest.digest(entradaContada.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Deduplicação do orçamento indisponível.", falha);
        }
    }

    synchronized void reservarGeracao(long tokens) {
        if (emCurso && !encerrado && tokens > MAX_ENTRADA) {
            throw new EntradaExcedida(tokens);
        }
        if (!emCurso || encerrado || geracoes <= 0 || tokens <= 0 || tokens > MAX_ENTRADA || tokens > entrada) {
            throw new IllegalStateException("Contagem OpenAI inconclusiva ou acima do orçamento.");
        }
        long custo = tarifa.custoNanodolares(tokens, JornadaSimulacao.MAX_TOKENS);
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

    Tarifa tarifa() {
        return tarifa;
    }

    enum Tarifa {
        LUNA("gpt-6-luna", 125, 500),
        TERRA("gpt-6.1-terra", 1250, 5000);

        private final String modelo;
        private final int escritaCache30Min;
        private final int saida;

        Tarifa(String modelo, int escritaCache30Min, int saida) {
            this.modelo = modelo;
            this.escritaCache30Min = escritaCache30Min;
            this.saida = saida;
        }

        String modelo() {
            return modelo;
        }

        long custoNanodolares(long tokensEntrada, long tokensSaida) {
            return tokensEntrada * escritaCache30Min + tokensSaida * saida;
        }

        long reservaMaxima(int chamadas) {
            return chamadas * custoNanodolares(MAX_ENTRADA, JornadaSimulacao.MAX_TOKENS);
        }
    }

    static final class EntradaExcedida extends IllegalStateException {
        private final long tokens;

        EntradaExcedida(long tokens) {
            super("Contagem OpenAI inconclusiva ou acima do orçamento.");
            this.tokens = tokens;
        }

        long tokens() {
            return tokens;
        }
    }
}
