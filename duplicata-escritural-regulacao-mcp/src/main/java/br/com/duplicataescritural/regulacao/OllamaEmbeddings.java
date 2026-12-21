package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class OllamaEmbeddings {
    static final URI LOCAL = URI.create("http://127.0.0.1:11434");
    static final String MODELO = "embeddinggemma:300m-qat-q4_0";
    private static final int DIMENSOES = 768;
    private static final int LIMITE_BYTES = 16 * 1024 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final URI servidor;

    OllamaEmbeddings(URI servidor) {
        if (!"http".equals(servidor.getScheme()) || !"127.0.0.1".equals(servidor.getHost())
                || servidor.getRawUserInfo() != null) {
            throw new IllegalArgumentException("O serviço de embeddings deve estar no loopback.");
        }
        this.servidor = servidor;
    }

    Lote gerar(List<String> entradas, String digestEsperado) throws IOException {
        String digest = digestLocal();
        if (digestEsperado != null && !digest.equals(digestEsperado)) {
            throw new IOException("O modelo mudou desde a indexação.");
        }
        JsonNode resposta = chamar("/api/embed", JSON.writeValueAsBytes(Map.of(
                "model", MODELO, "input", entradas, "truncate", false, "keep_alive", 0,
                "options", Map.of("num_gpu", 0))));
        JsonNode embeddings = resposta.path("embeddings");
        if (!MODELO.equals(resposta.path("model").asString()) || !embeddings.isArray()
                || embeddings.size() != entradas.size()) {
            throw new IOException("Resposta de embeddings incompatível.");
        }
        var vetores = new ArrayList<float[]>(entradas.size());
        for (JsonNode embedding : embeddings) {
            vetores.add(vetor(embedding));
        }
        if (!digest.equals(digestLocal())) {
            throw new IOException("O modelo mudou durante a geração dos embeddings.");
        }
        return new Lote(digest, vetores);
    }

    private String digestLocal() throws IOException {
        JsonNode modelos = chamar("/api/tags", null).path("models");
        if (!modelos.isArray()) {
            throw new IOException("Lista de modelos incompatível.");
        }
        for (JsonNode modelo : modelos) {
            if (MODELO.equals(modelo.path("name").asString(""))) {
                String digest = modelo.path("digest").asString("");
                if (digest.matches("[0-9a-f]{64}")) {
                    return digest;
                }
            }
        }
        throw new IOException("Modelo de embeddings local indisponível.");
    }

    private JsonNode chamar(String rota, byte[] corpo) throws IOException {
        var conexao = (HttpURLConnection) servidor.resolve(rota).toURL().openConnection(Proxy.NO_PROXY);
        conexao.setInstanceFollowRedirects(false);
        conexao.setConnectTimeout(2000);
        conexao.setReadTimeout(8000);
        try {
            if (corpo != null) {
                conexao.setRequestMethod("POST");
                conexao.setDoOutput(true);
                conexao.setFixedLengthStreamingMode(corpo.length);
                conexao.setRequestProperty("Content-Type", "application/json");
                try (var saida = conexao.getOutputStream()) {
                    saida.write(corpo);
                }
            }
            if (conexao.getResponseCode() != 200) {
                throw new IOException("Falha HTTP na consulta ao Ollama local.");
            }
            try (var resposta = conexao.getInputStream()) {
                byte[] bytes = resposta.readNBytes(LIMITE_BYTES + 1);
                if (bytes.length > LIMITE_BYTES) {
                    throw new IOException("Resposta do Ollama excede o limite.");
                }
                return JSON.readTree(bytes);
            }
        } finally {
            conexao.disconnect();
        }
    }

    static float[] vetor(JsonNode valores) throws IOException {
        if (!valores.isArray() || valores.size() != DIMENSOES) {
            throw new IOException("Dimensões de embedding incompatíveis.");
        }
        var vetor = new float[DIMENSOES];
        double norma = 0;
        for (int i = 0; i < vetor.length; i++) {
            JsonNode valor = valores.get(i);
            if (!valor.isNumber() || !Float.isFinite(valor.floatValue())) {
                throw new IOException("Valor de embedding inválido.");
            }
            vetor[i] = valor.floatValue();
            norma = Math.hypot(norma, vetor[i]);
        }
        if (norma == 0) {
            throw new IOException("Embedding com norma zero.");
        }
        for (int i = 0; i < vetor.length; i++) {
            vetor[i] = (float) (vetor[i] / norma);
        }
        return vetor;
    }

    record Lote(String digest, List<float[]> vetores) { }
}
