package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import javax.net.ssl.SSLContext;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.env.PropertyResolver;

@SpringBootConfiguration
public class AgenteFinanciamento {
    public static void main(String[] args) {
        if (args.length > 0 && "--regulacao".equals(args[0])) {
            try {
                System.out.println(consultarRegulacao(args, new BufferedInputStream(System.in)));
            } catch (Exception falha) {
                System.err.println("Consulta regulatória indisponível ou argumentos inválidos.");
                System.exit(1);
            }
            return;
        }
        try (var contexto = new SpringApplicationBuilder(AgenteFinanciamento.class)
                .web(WebApplicationType.NONE)
                .properties("spring.config.name=agente-financiamento")
                .run()) {
            var ambiente = contexto.getEnvironment();
            var modelo = selecionarModelo(ambiente, ConfiguracaoOllama::modeloLocal, ConfiguracaoOpenAi::modelo);
            var recurso = URI.create(ambiente.getRequiredProperty("agente.mcp.recurso"));
            var token = ambiente.getProperty("AGENTE_MCP_ACCESS_TOKEN");
            var jornada = new JornadaSimulacao(modelo);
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
            System.err.println("Jornada indisponível. Confira o provedor LLM selecionado e a configuração do MCP.");
            System.exit(1);
        }
    }

    static String consultarRegulacao(String[] args, BufferedInputStream entrada) throws Exception {
        if (args.length < 2 || args[1].isBlank()) {
            throw new IllegalArgumentException("Informe o diretório da distribuição regulatória.");
        }
        var linha = lerLinha(entrada, 4096);
        if (linha == null || linha.isBlank()) {
            throw new IllegalArgumentException("Informe os argumentos da consulta em uma linha JSON.");
        }
        var argumentos = McpJsonDefaults.getMapper().readValue(linha, new TypeRef<Map<String, Object>>() { });
        return ClienteMcpRegulacao.consultar(Path.of(args[1]), argumentos,
                Arrays.asList(args).subList(2, args.length));
    }

    static ChatModel selecionarModelo(PropertyResolver ambiente, Supplier<ChatModel> ollama,
            BiFunction<String, String, ChatModel> openAi) {
        return switch (ambiente.getProperty("AGENTE_LLM_PROVEDOR", "ollama")) {
            case "ollama" -> ollama.get();
            case "openai" -> {
                var nomeModelo = ambiente.getProperty("AGENTE_LLM_OPENAI_MODELO");
                var chave = ambiente.getProperty("OPENAI_API_KEY");
                if (nomeModelo == null || nomeModelo.isBlank() || chave == null || chave.isBlank()) {
                    throw new IllegalArgumentException("Configure AGENTE_LLM_OPENAI_MODELO e OPENAI_API_KEY.");
                }
                var modelo = openAi.apply(nomeModelo, chave);
                System.err.println("OpenAI selecionada. Use apenas dados fictícios. O pedido e a definição da ferramenta "
                        + "serão enviados à OpenAI antes da confirmação MCP. A inferência pode ser faturada.");
                yield modelo;
            }
            default -> throw new IllegalArgumentException("Selecione ollama ou openai em AGENTE_LLM_PROVEDOR.");
        };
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
