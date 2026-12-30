package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import javax.sql.DataSource;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

class RegistroIntencaoDesabilitadoTests {
    @ParameterizedTest
    @CsvSource({"local, false", "default, true"})
    void iniciaSemDatasourceOuMigracaoForaDaAtivacaoDoRegistro(String perfil, boolean habilitada) throws Exception {
        try (var contexto = new SpringApplicationBuilder(FinanciamentoApplication.class)
                .web(WebApplicationType.SERVLET).run(
                        "--spring.profiles.active=" + perfil, "--financiamento.intencao.habilitada=" + habilitada,
                        "--financiamento.intencao.interface-habilitada=true",
                        "--financiamento.mcp.habilitado=false", "--spring.flyway.enabled=true",
                        "--server.address=127.0.0.1", "--server.port=0",
                        "--spring.datasource.url=jdbc:postgresql://localhost:1/ignorado",
                        "--spring.flyway.url=jdbc:postgresql://localhost:1/ignorado",
                        "--financiamento.signataria.token=" + "a".repeat(43))) {
            assertThat(contexto.getBeansOfType(DataSource.class)).isEmpty();
            assertThat(contexto.getBeansOfType(Flyway.class)).isEmpty();
            assertThat(contexto.getBeansOfType(ServicoRegistroIntencao.class)).isEmpty();
            var porta = ((WebServerApplicationContext) contexto).getWebServer().getPort();
            try (var cliente = HttpClient.newHttpClient()) {
                var requisicao = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/intencoes/entrar")).build();
                assertThat(cliente.send(requisicao, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(404);
            }
        }
    }
}
