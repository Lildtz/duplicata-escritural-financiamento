package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.sun.management.OperatingSystemMXBean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

@Tag("modelo-real")
@EnabledIfEnvironmentVariable(named = "TESTE_OLLAMA_LOCAL", matches = "1")
@Timeout(value = 7, unit = TimeUnit.MINUTES)
class EnsaioRegulatorioOllamaTests {
    private static final OperatingSystemMXBean MEMORIA = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);

    @BeforeEach
    void exigeOllamaLocal() {
        assertEquals("1", System.getenv("OLLAMA_NO_CLOUD"));
        assertEquals("127.0.0.1:11434", System.getenv("OLLAMA_HOST"));
    }

    @Test
    void avaliaSinteseEAbstencaoDoDatasetExistente() throws IOException {
        var consulta = new ConsultaCatalogo(SinteseRegulatoriaTests.catalogoAvaliacao(), null, null, OllamaLocal.ENDERECO);
        for (var caso : SinteseRegulatoriaTests.cenariosRag()) {
            var id = caso.path("id").asString();
            if (Set.of("RAG-02", "RAG-03").contains(id)) {
                continue;
            }
            var data = caso.has("data") ? LocalDate.parse(caso.path("data").asString()) : null;
            var resultado = consultar(id, consulta, caso.path("pergunta").asString(), data, true);
            assertEquals(caso.path("estado").asString(), resultado.estado().name(), id);
            assertEquals(caso.path("sintese").asString(), resultado.sintese().name(), id);
            assertEquals(caso.path("fichas").values().stream().map(ficha -> ficha.asString()).toList(),
                    ids(resultado), id);
            if ("RAG-01".equals(id)) {
                assertEquals(1, resultado.afirmacoes().size());
                var afirmacao = resultado.afirmacoes().getFirst();
                assertEquals(List.of("janela-zafira"), afirmacao.referencias().stream()
                        .map(CatalogoRegulatorio.Evidencia::id).toList());
                assertTrue(afirmacao.texto().matches("(?iu)A janela Zafira (dura|é de) (4|quatro) dias\\.?"),
                        afirmacao.texto());
            } else {
                assertTrue(resultado.afirmacoes().isEmpty(), id);
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "TESTE_EMBEDDING_LOCAL", matches = "1")
    void calibraEReavaliaRecuperacaoComCatalogoVersionado(@TempDir Path diretorio) throws IOException {
        CatalogoRegulatorio catalogo;
        try (var dados = CatalogoRegulatorio.class.getResourceAsStream("catalogo.tsv");
             var manifesto = CatalogoRegulatorio.class.getResourceAsStream("catalogo.sha256")) {
            catalogo = CatalogoRegulatorio.carregar(dados, manifesto);
        }
        assertEquals(8, catalogo.evidencias().size());
        long inicio = iniciarEtapa();
        try (var local = new OllamaLocal(OllamaLocal.ENDERECO, System::nanoTime, inicio)) {
            IndiceSemantico.indexar(diretorio, catalogo, new OllamaEmbeddings(local));
        } finally {
            registrar("RAG-INDICE", inicio);
        }
        var indice = IndiceSemantico.carregar(diretorio, catalogo);
        assertNotNull(indice);
        double positivo = similaridade(indice, "Em qual sistema nasce o documento comercial eletrônico?",
                Set.of("lei-13775-art-3"), "RAG-CAL-POS");
        double negativo = similaridade(indice, "Quem julga reclamações de vizinhos por barulho?",
                indice.vetores().keySet(), "RAG-CAL-NEG");
        assertTrue(positivo > Math.max(0, negativo), "As duas consultas de calibração não se separam.");
        double limiar = (positivo + Math.max(0, negativo)) / 2.0;
        System.out.printf("RAG catálogo=%s modelo=%s digest=%s limiar=%s%n",
                catalogo.revisao(), indice.modelo(), indice.digest(), limiar);

        var lexical = new ConsultaCatalogo(catalogo, null, null, OllamaLocal.ENDERECO);
        var semantica = new ConsultaCatalogo(catalogo, diretorio, limiar, OllamaLocal.ENDERECO);
        for (String pergunta : List.of("resolucao art. 26", "agenda online", "opt-out financiador")) {
            var esperado = consultar("RAG-LEX-BASE", lexical, pergunta, null, false);
            var hibrido = consultar("RAG-LEX-TESTE", semantica, pergunta, null, false);
            assertFalse(esperado.fichas().isEmpty(), pergunta);
            assertEquals(esperado.fichas(), hibrido.fichas(), pergunta);
            assertEquals(ConsultaCatalogo.Recuperacao.LEXICAL, hibrido.recuperacao());
        }
        var casos = List.of(
                new Parafrase("Quem permite que participantes vejam a carteira de recebíveis?", Set.of("bcb-339-art-26")),
                new Parafrase("Como retirar a permissão de acesso à carteira?",
                        Set.of("convencao-anexo-i-13", "b3-mn-opt-in-out", "b3-mo-opt-out")),
                new Parafrase("Onde vejo o retorno quando a solicitação de dados da carteira terminar?",
                        Set.of("b3-mo-agenda-online")),
                new Parafrase("Em que ambiente se cria a duplicata digital?", Set.of("lei-13775-art-3")));
        int acertos = 0;
        for (int i = 0; i < casos.size(); i++) {
            var caso = casos.get(i);
            boolean sintetizar = i == 2;
            var resultado = consultar("RAG-P" + (i + 1), semantica, caso.pergunta(), null, sintetizar);
            assertEquals(ConsultaCatalogo.Recuperacao.SEMANTICA, resultado.recuperacao(), caso.pergunta());
            if (ids(resultado).stream().anyMatch(caso.fichas()::contains)) {
                acertos++;
            }
            if (sintetizar) {
                assertEquals(ConsultaCatalogo.Sintese.GERADA, resultado.sintese());
                assertTrue(ids(resultado).stream().anyMatch(caso.fichas()::contains));
                resultado.afirmacoes().forEach(afirmacao -> System.out.printf("RAG-P3 %s %s%n",
                        afirmacao.referencias().stream().map(CatalogoRegulatorio.Evidencia::id).toList(),
                        afirmacao.texto()));
            }
        }
        var assunto = consultar("RAG-NEG-ASSUNTO", semantica, "Qual a alíquota do imposto de importação?", null, false);
        var data = consultar("RAG-NEG-DATA", semantica, "resolucao art. 26", LocalDate.parse("2020-01-01"), false);
        assertTrue(acertos >= 3, "Paráfrases com ficha esperada entre as três primeiras: " + acertos);
        assertEquals(ConsultaCatalogo.Recuperacao.SEMANTICA, assunto.recuperacao());
        assertEquals(ConsultaCatalogo.Estado.SEM_EVIDENCIAS, assunto.estado());
        assertEquals(ConsultaCatalogo.Estado.SEM_COBERTURA_TEMPORAL, data.estado());
    }

    private static double similaridade(IndiceSemantico indice, String pergunta, Set<String> fichas, String caso)
            throws IOException {
        long inicio = iniciarEtapa();
        try (var local = new OllamaLocal(OllamaLocal.ENDERECO, System::nanoTime, inicio)) {
            var vetor = new OllamaEmbeddings(local).gerar(List.of("task: search result | query: " + pergunta),
                    indice.digest()).vetores().getFirst();
            return fichas.stream().mapToDouble(id -> IndiceSemantico.similaridade(vetor, indice.vetores().get(id)))
                    .max().orElseThrow();
        } finally {
            registrar(caso, inicio);
        }
    }

    private static ConsultaCatalogo.Resultado consultar(String caso, ConsultaCatalogo consulta, String pergunta,
            LocalDate data, boolean sintetizar) {
        long inicio = iniciarEtapa();
        try {
            return consulta.consultar(pergunta, data, sintetizar, System::nanoTime, inicio);
        } finally {
            registrar(caso, inicio);
        }
    }

    private static List<String> ids(ConsultaCatalogo.Resultado resultado) {
        return resultado.fichas().stream().map(CatalogoRegulatorio.Evidencia::id).toList();
    }

    private static long iniciarEtapa() {
        assertTrue(MEMORIA.getFreeMemorySize() / (1024 * 1024) >= 2048, "RAM livre abaixo de 2.048 MiB.");
        return System.nanoTime();
    }

    private static void registrar(String caso, long inicio) {
        long ram = MEMORIA.getFreeMemorySize() / (1024 * 1024);
        System.out.printf("%s ms=%d RAM_MiB=%d%n", caso, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio), ram);
        assertTrue(ram >= 512, "RAM livre abaixo de 512 MiB.");
    }

    private record Parafrase(String pergunta, Set<String> fichas) { }
}
