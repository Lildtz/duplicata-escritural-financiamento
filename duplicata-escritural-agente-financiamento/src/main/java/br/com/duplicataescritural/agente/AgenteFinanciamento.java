package br.com.duplicataescritural.agente;

import java.net.URI;
import javax.net.ssl.SSLContext;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

@SpringBootConfiguration
public class AgenteFinanciamento {
    public static void main(String[] args) {
        try (var contexto = new SpringApplicationBuilder(AgenteFinanciamento.class)
                .web(WebApplicationType.NONE)
                .properties("spring.config.name=agente-financiamento")
                .run()) {
            var ambiente = contexto.getEnvironment();
            var recurso = URI.create(ambiente.getRequiredProperty("agente.mcp.recurso"));
            var token = ambiente.getProperty("AGENTE_MCP_ACCESS_TOKEN");
            new ClienteMcpFinanciamento().descobrir(recurso, token, SSLContext.getDefault());
            System.out.println("Ferramenta de simulação descoberta por MCP.");
        } catch (Exception falha) {
            System.err.println("Descoberta MCP falhou. Confira o recurso local, a confiança TLS e a credencial.");
            System.exit(1);
        }
    }
}
