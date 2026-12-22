package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

record OllamaEmbeddings(OllamaLocal ollama) {
    static final String MODELO = "embeddinggemma:300m-qat-q4_0";
    private static final int DIMENSOES = 768;

    Lote gerar(List<String> entradas, String digestEsperado) throws IOException {
        String digest = digestLocal();
        if (digestEsperado != null && !digest.equals(digestEsperado)) {
            throw new IOException("O modelo mudou desde a indexação.");
        }
        var vetores = ollama.inferir("/api/embed", OllamaLocal.JSON.writeValueAsBytes(Map.of(
                "model", MODELO, "input", entradas, "truncate", false, "keep_alive", 0,
                "options", Map.of("num_gpu", 0))), resposta -> validarVetores(resposta, entradas.size()));
        if (!digest.equals(digestLocal())) {
            throw new IOException("O modelo mudou durante a geração dos embeddings.");
        }
        return new Lote(digest, vetores);
    }

    private static List<float[]> validarVetores(JsonNode resposta, int quantidade) throws IOException {
        JsonNode embeddings = resposta.path("embeddings");
        if (!MODELO.equals(resposta.path("model").asString()) || !embeddings.isArray()
                || embeddings.size() != quantidade) {
            throw new IOException("Resposta de embeddings incompatível.");
        }
        var vetores = new ArrayList<float[]>(quantidade);
        for (JsonNode embedding : embeddings) {
            vetores.add(vetor(embedding));
        }
        return vetores;
    }

    private String digestLocal() throws IOException {
        JsonNode modelos = ollama.chamar("/api/tags", null).path("models");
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
