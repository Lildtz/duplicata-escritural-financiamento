package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.net.ssl.SSLContext;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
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
            var proposta = ambiente.getRequiredProperty("AGENTE_MODELO_SIMULADO_PROPOSTA");
            var jornada = new JornadaSimulacao(prompt -> new ChatResponse(List.of(new Generation(
                    AssistantMessage.builder().toolCalls(List.of(new AssistantMessage.ToolCall(
                            "simulada", "function", "simular_desconto_duplicatas", proposta))).build()))));
            var entrada = new BufferedInputStream(System.in);
            System.err.println("Digite o pedido de simulação em uma linha.");
            var pedido = lerLinha(entrada, JornadaSimulacao.MAX_PEDIDO_BYTES);
            var resultado = jornada.executar(pedido, recurso, token, SSLContext.getDefault(), premissas -> {
                System.err.println("Premissas propostas (tarifa null significa desconhecida).");
                System.err.println(premissas);
                System.err.println("Digite SIM para confirmar exatamente estas premissas.");
                return "SIM".equals(lerLinha(entrada, 3));
            });
            System.out.println(resultado);
        } catch (JornadaSimulacao.Falha falha) {
            System.err.println("Jornada encerrada com " + falha.getMessage());
            System.exit(1);
        } catch (Exception falha) {
            System.err.println("Jornada indisponível. Confira a configuração local do modelo simulado e do MCP.");
            System.exit(1);
        }
    }

    private static String lerLinha(BufferedInputStream entrada, int maximo) {
        var linha = new ByteArrayOutputStream();
        try {
            int byteLido;
            while ((byteLido = entrada.read()) != -1 && byteLido != '\n') {
                if (linha.size() == maximo + 1) {
                    return null;
                }
                linha.write(byteLido);
            }
        } catch (IOException falha) {
            return null;
        }
        var texto = linha.toString(StandardCharsets.UTF_8);
        if (texto.endsWith("\r")) {
            texto = texto.substring(0, texto.length() - 1);
        }
        return texto.getBytes(StandardCharsets.UTF_8).length <= maximo ? texto : null;
    }
}
