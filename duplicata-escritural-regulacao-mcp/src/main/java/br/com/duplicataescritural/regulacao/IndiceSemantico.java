package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import br.com.duplicataescritural.regulacao.CatalogoRegulatorio.Evidencia;

record IndiceSemantico(int formato, String catalogo, String modelo, String digest, Map<String, float[]> vetores) {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final String ARQUIVO = "indice-regulatorio.json";
    private static final int FORMATO = 1;
    private static final int LIMITE_BYTES = 16 * 1024 * 1024;

    static void indexar(Path diretorio, CatalogoRegulatorio catalogo, OllamaEmbeddings embeddings) throws IOException {
        if (!Files.isDirectory(diretorio)) {
            throw new IOException("Diretório do índice indisponível.");
        }
        var fichas = catalogo.evidencias();
        // A versão do formato também identifica o texto de entrada usado para gerar os vetores.
        var entradas = fichas.stream().map(e -> "title: " + e.documento() + " | text: " + e.localizador()
                + ". " + e.nota()).toList();
        var lote = embeddings.gerar(entradas, null);
        var vetores = new LinkedHashMap<String, float[]>();
        for (int i = 0; i < fichas.size(); i++) {
            vetores.put(fichas.get(i).id(), lote.vetores().get(i));
        }
        var indice = new IndiceSemantico(FORMATO, catalogo.revisao(), OllamaEmbeddings.MODELO, lote.digest(), vetores);
        byte[] bytes = JSON.writeValueAsBytes(indice);
        if (bytes.length > LIMITE_BYTES) {
            throw new IOException("Índice excede o limite.");
        }

        Path candidato = Files.createTempFile(diretorio, "indice-regulatorio-", ".tmp");
        try {
            Files.write(candidato, bytes);
            Files.move(candidato, diretorio.resolve(ARQUIVO), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(candidato);
        }
    }

    static IndiceSemantico carregar(Path diretorio, CatalogoRegulatorio catalogo) throws IOException {
        try (var arquivo = Files.newInputStream(diretorio.resolve(ARQUIVO))) {
            byte[] bytes = arquivo.readNBytes(LIMITE_BYTES + 1);
            if (bytes.length > LIMITE_BYTES) {
                throw new IOException("Índice excede o limite.");
            }
            var indice = JSON.readTree(bytes);
            String digest = indice.path("digest").asString("");
            var dados = indice.path("vetores");
            if (!indice.path("formato").isIntegralNumber() || !indice.path("formato").canConvertToInt()
                    || indice.path("formato").asInt() != FORMATO
                    || !catalogo.revisao().equals(indice.path("catalogo").asString())
                    || !OllamaEmbeddings.MODELO.equals(indice.path("modelo").asString())
                    || !digest.matches("[0-9a-f]{64}") || !dados.isObject()
                    || dados.size() != catalogo.evidencias().size()) {
                throw new IOException("Índice incompatível com o catálogo ou modelo.");
            }
            var vetores = new LinkedHashMap<String, float[]>();
            for (Evidencia ficha : catalogo.evidencias()) {
                vetores.put(ficha.id(), OllamaEmbeddings.vetor(dados.path(ficha.id())));
            }
            return new IndiceSemantico(FORMATO, catalogo.revisao(), OllamaEmbeddings.MODELO, digest, vetores);
        }
    }

    List<Evidencia> buscar(String consulta, List<Evidencia> elegiveis, double limiar, OllamaEmbeddings embeddings)
            throws IOException {
        var vetorConsulta = embeddings.gerar(List.of("task: search result | query: " + consulta), digest)
                .vetores().getFirst();
        record Resultado(Evidencia evidencia, double similaridade) { }
        return elegiveis.stream()
                .map(e -> new Resultado(e, similaridade(vetorConsulta, vetores.get(e.id()))))
                .filter(r -> r.similaridade() >= limiar)
                .sorted(Comparator.comparingDouble(Resultado::similaridade).reversed()
                        .thenComparing(r -> r.evidencia().id()))
                .limit(3)
                .map(Resultado::evidencia)
                .toList();
    }

    private static double similaridade(float[] a, float[] b) {
        double soma = 0;
        for (int i = 0; i < a.length; i++) {
            soma += (double) a[i] * b[i];
        }
        return Math.clamp(soma, -1, 1);
    }
}
