package br.com.duplicataescritural.agente;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PublicacaoResultadoTests {
    @Test
    void preservaJsonQuandoResumoFalhaESanitizaMensagem() {
        var json = "{\"estado\":\"CALCULADA\"}";
        var dados = Map.of("estado", "CALCULADA", "custos", Map.of("valorLiquidoEstimado", "dado-ficticio-privado"));
        var turno = new JornadaSimulacao.Turno(json, null, false, dados);
        var resultados = new ByteArrayOutputStream();
        var mensagens = new ByteArrayOutputStream();

        try (var stdout = new PrintStream(resultados, false, StandardCharsets.UTF_8);
                var stderr = new PrintStream(mensagens, false, StandardCharsets.UTF_8)) {
            AgenteFinanciamento.publicarResultado(turno, true, stdout, stderr);
        }

        assertThat(resultados.toString(StandardCharsets.UTF_8)).isEqualTo(json + System.lineSeparator());
        assertThat(mensagens.toString(StandardCharsets.UTF_8))
                .isEqualTo("Resumo financeiro indisponível." + System.lineSeparator());
    }
}
