package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Predicate;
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
    private static final String RETOMAR = ":retomar";
    private static final String AUTO = "--auto";
    private static final String JORNADA_INDISPONIVEL =
            "Jornada indisponível. Confira o provedor LLM selecionado e a configuração do MCP.";

    public static void main(String[] args) {
        if (args.length > 0 && "--web".equals(args[0])) {
            AgenteWeb.iniciar(Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        var modos = new ArrayList<>(Arrays.asList(args));
        boolean resumo = modos.remove("--resumo");
        if (resumo) {
            if (!modos.isEmpty() && (modos.size() != 1 || !(modos.contains("--planejar") || modos.contains(AUTO)))) {
                System.err.println("Use --resumo na simulação avulsa ou combine com --planejar ou --auto.");
                System.exit(1);
                return;
            }
            args = modos.toArray(String[]::new);
        }
        if (args.length > 0 && "--regulacao".equals(args[0])) {
            try {
                System.out.println(consultarRegulacao(args, new BufferedInputStream(System.in)));
            } catch (Exception falha) {
                System.err.println("Consulta regulatória indisponível ou argumentos inválidos.");
                System.exit(1);
            }
            return;
        }
        boolean automatico = args.length == 1 && AUTO.equals(args[0]);
        if (!automatico && Arrays.asList(args).contains(AUTO)) {
            System.err.println("Use --auto como único argumento.");
            System.exit(1);
            return;
        }
        try (var contexto = new SpringApplicationBuilder(AgenteFinanciamento.class)
                .web(WebApplicationType.NONE)
                .properties("spring.config.name=agente-financiamento")
                .run()) {
            var ambiente = contexto.getEnvironment();
            boolean interativa = args.length == 1 && "--sessao".equals(args[0]);
            boolean planejamento = args.length == 1 && "--planejar".equals(args[0]);
            var metricas = MetricasInferencia.iniciar(() -> ambiente.getProperty(MetricasInferencia.DIRETORIO));
            var entrada = new BufferedInputStream(System.in);
            String pedidoPlanejamento = null;
            if (planejamento) {
                System.err.println("Digite o pedido de planejamento em uma linha de texto ou JSON.");
                pedidoPlanejamento = lerLinha(entrada, JornadaSimulacao.MAX_PEDIDO_BYTES);
            }
            Supplier<ChatModel> ollama = () -> ConfiguracaoOllama.modeloLocal(metricas);
            var modelo = JornadaSimulacao.pedidoEstruturado(pedidoPlanejamento) ? null
                    : selecionarModelo(ambiente, ollama,
                    (nome, chave) -> ConfiguracaoOpenAi.modelo(nome, chave, metricas, automatico));
            var recurso = URI.create(ambiente.getRequiredProperty("agente.mcp.recurso"));
            var token = ambiente.getProperty("AGENTE_MCP_ACCESS_TOKEN");
            var jornada = new JornadaSimulacao(modelo, System::nanoTime, metricas,
                    "openai".equals(ambiente.getProperty("AGENTE_LLM_PROVEDOR"))
                            ? pedido -> confirmarEnvioOpenAi(entrada, System.err, pedido) : null);
            if (interativa) {
                var tls = SSLContext.getDefault();
                executarSessao(entrada, System.out, System.err, (pedido, confirmar) ->
                        jornada.executarTurno(pedido, recurso, token, tls, confirmar));
                return;
            }
            if (!planejamento) {
                System.err.println(automatico ? "Digite um pedido financeiro em uma linha de texto."
                        : "Digite o pedido de simulação em uma linha.");
            }
            var linha = planejamento ? pedidoPlanejamento : lerLinha(entrada, JornadaSimulacao.MAX_PEDIDO_BYTES);
            var tls = SSLContext.getDefault();
            Predicate<String> confirmacao = premissas -> automatico
                    ? confirmarOperacaoAutomatica(entrada, System.err, premissas)
                    : confirmar(entrada, System.err, premissas, false, planejamento);
            var ferramenta = automatico ? null : planejamento ? ClienteMcpFinanciamento.PLANEJAR : ClienteMcpFinanciamento.SIMULAR;
            var turno = jornada.executarTurno(new JornadaSimulacao.Pedido(linha, null), recurso, token, tls, confirmacao,
                    ferramenta);
            publicarResultado(turno, resumo, System.out, System.err);
        } catch (JornadaSimulacao.Falha falha) {
            System.err.println("Jornada encerrada com " + falha.getMessage());
            if (automatico && "ESCLARECIMENTO_NECESSARIO".equals(falha.getMessage())) {
                System.err.println("Informe se deseja calcular o líquido das Duplicatas ou compor uma seleção para "
                        + "uma meta líquida. Complete Agenda, IUDs, taxa, IOF e tarifa e confira o acesso à operação. "
                        + "Para uma consulta regulatória, use --regulacao.");
            }
            if (args.length == 1 && "--planejar".equals(args[0]) && "PROPOSTA_INVALIDA".equals(falha.getMessage())) {
                System.err.println("Informe Agenda, IUDs, objetivo líquido, taxa mensal, regime de IOF e tarifa. "
                        + "Se houver limite de prazo, indique o vencimento máximo por Duplicata em dias corridos.");
            }
            System.exit(1);
        } catch (Exception falha) {
            System.err.println(JORNADA_INDISPONIVEL);
            System.exit(1);
        }
    }

    static void publicarResultado(JornadaSimulacao.Turno turno, boolean resumo, PrintStream saida, PrintStream mensagens) {
        saida.println(turno.resposta());
        if (resumo) {
            try {
                mensagens.println(ResumoFinanceiro.formatar(turno.dados()));
            } catch (RuntimeException falha) {
                mensagens.println("Resumo financeiro indisponível.");
            }
        }
    }

    static void executarSessao(BufferedInputStream entrada, PrintStream saida, PrintStream mensagens,
            BiFunction<JornadaSimulacao.Pedido, Predicate<String>, JornadaSimulacao.Turno> executar) {
        String premissasRetidas = null;
        mensagens.println("Digite um pedido por linha. Use :retomar <pedido>, :limpar ou :sair.");
        String pedido;
        while ((pedido = lerLinha(entrada, JornadaSimulacao.MAX_PEDIDO_BYTES, true)) != null
                && !":sair".equals(pedido)) {
            if (":limpar".equals(pedido)) {
                mensagens.println(premissasRetidas == null ? "Memória da sessão vazia." : "Memória da sessão limpa.");
                premissasRetidas = null;
                continue;
            }
            try {
                var turno = executar.apply(pedidoDaSessao(pedido, premissasRetidas),
                        premissas -> confirmar(entrada, mensagens, premissas, true, false));
                if (turno.atualizarMemoria()) {
                    premissasRetidas = turno.premissas();
                }
                saida.println(turno.resposta());
            } catch (JornadaSimulacao.Falha falha) {
                if (falha.limparMemoria()) {
                    premissasRetidas = null;
                }
                mensagens.println("Turno encerrado com " + falha.getMessage());
                switch (falha.getMessage()) {
                    case "RETOMADA_SEM_CONTEXTO", "RETOMADA_INVALIDA", "RECORTE_ALTERADO" ->
                            mensagens.println("Informe um pedido completo com Agenda e IUDs.");
                    case "CONTEXTO_EXCEDIDO" -> mensagens.println("Reformule a retomada com um pedido mais curto.");
                    case "FALHA_MODELO_RETOMADA" ->
                            mensagens.println("Confira o provedor ou reformule a retomada com um pedido mais curto.");
                    default -> { }
                }
            } catch (RuntimeException falha) {
                premissasRetidas = null;
                mensagens.println(JORNADA_INDISPONIVEL);
            }
        }
    }

    private static JornadaSimulacao.Pedido pedidoDaSessao(String linha, String premissasRetidas) {
        if (!linha.equals(RETOMAR) && !linha.startsWith(RETOMAR + " ")) {
            return new JornadaSimulacao.Pedido(linha, null);
        }
        if (premissasRetidas == null) {
            throw new JornadaSimulacao.Falha("RETOMADA_SEM_CONTEXTO");
        }
        var pedido = linha.substring(RETOMAR.length()).strip();
        if (pedido.isEmpty()) {
            throw new JornadaSimulacao.Falha("RETOMADA_INVALIDA");
        }
        return new JornadaSimulacao.Pedido(pedido, premissasRetidas);
    }

    private static boolean confirmar(BufferedInputStream entrada, PrintStream mensagens, String premissas,
            boolean consumirLinhaLonga, boolean planejamento) {
        mensagens.println(planejamento ? "Premissas propostas para planejamento (taxa mensal em fração)."
                : "Premissas propostas (tarifa null significa desconhecida).");
        mensagens.println(premissas);
        mensagens.println("Digite SIM para confirmar exatamente estas premissas.");
        return "SIM".equals(lerLinha(entrada, 3, consumirLinhaLonga));
    }

    static boolean confirmarOperacaoAutomatica(BufferedInputStream entrada, PrintStream mensagens, String proposta) {
        mensagens.println(proposta);
        mensagens.println("Digite SIM para confirmar a operação e as premissas exibidas. A taxa mensal está em fração.");
        return "SIM".equals(lerLinha(entrada, 3));
    }

    static boolean confirmarEnvioOpenAi(BufferedInputStream entrada, PrintStream mensagens, JornadaSimulacao.Pedido pedido) {
        mensagens.println("Destino do envio: " + ConfiguracaoOpenAi.DESTINO);
        mensagens.println("A contagem e a geração recebem o pedido, as instruções e as operações disponíveis ao turno.");
        mensagens.println("O envio inclui as definições das ferramentas ou o formato da decisão, conforme o modo.");
        if (pedido.premissasAnteriores() != null) {
            mensagens.println("A retomada também envia Agenda, IUDs, taxa mensal, enquadramento de IOF e tarifa retidos.");
        }
        mensagens.println("Use apenas dados fictícios. Digite ENVIAR para autorizar o envio deste turno.");
        return "ENVIAR".equals(lerLinha(entrada, "ENVIAR".length(), true));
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
                if (!"1".equals(ambiente.getProperty("AGENTE_LLM_OPENAI_AUTORIZADO"))) {
                    throw new IllegalArgumentException("O ensaio OpenAI exige AGENTE_LLM_OPENAI_AUTORIZADO=1.");
                }
                if (chave.equals(ambiente.getProperty("AGENTE_MCP_ACCESS_TOKEN"))) {
                    throw new IllegalArgumentException("Configure credenciais distintas para OpenAI e MCP.");
                }
                var modelo = openAi.apply(nomeModelo, chave);
                System.err.println("OpenAI selecionada. Use apenas dados fictícios. Cada envio exige confirmação "
                        + "antes da confirmação MCP. A inferência pode ser faturada.");
                yield modelo;
            }
            default -> throw new IllegalArgumentException("Selecione ollama ou openai em AGENTE_LLM_PROVEDOR.");
        };
    }

    private static String lerLinha(BufferedInputStream entrada, int maximo) {
        return lerLinha(entrada, maximo, false);
    }

    private static String lerLinha(BufferedInputStream entrada, int maximo, boolean consumirLinhaLonga) {
        var linha = new ByteArrayOutputStream();
        try {
            int byteLido;
            while ((byteLido = entrada.read()) != -1 && byteLido != '\n') {
                if (!consumirLinhaLonga && linha.size() == maximo + 1) {
                    return null;
                }
                if (linha.size() < maximo + 2) {
                    linha.write(byteLido);
                }
            }
            if (byteLido == -1 && linha.size() == 0) {
                return null;
            }
        } catch (IOException falha) {
            return null;
        }
        var texto = linha.toString(StandardCharsets.UTF_8);
        if (texto.endsWith("\r")) {
            texto = texto.substring(0, texto.length() - 1);
        }
        return texto.getBytes(StandardCharsets.UTF_8).length <= maximo ? texto : "";
    }
}
