package br.com.duplicataescritural.financiamento.mcp;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import javax.net.ssl.SSLContext;

import br.com.duplicataescritural.agente.JornadaSimulacao;
import br.com.duplicataescritural.agente.SessaoAgenteFixture;
import br.com.duplicataescritural.agente.SessaoAgenteFixture.RejeicaoPremissa;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.definition.ToolDefinition;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

final class AvaliacaoOrquestracao {
    static final String VARIACOES_SHA256 = "77158a6a16c987625302023a2875eb5dbf8498de48359e963a745dc92127246b";
    private static final String SIMULAR = "simular_desconto_duplicatas";
    static final String PLANEJAR = PlanejarFinanciamentoMcp.NOME;
    private static final List<String> AMBAS = List.of(PLANEJAR, SIMULAR);
    private static final Set<String> DECIMAIS = Set.of("valorAlvoLiquido", "taxaDescontoMensal", "tarifa",
            "concentracaoNominalMaximaPorSacado");
    private static final JsonMapper JSON = new JsonMapper();

    record Caso(String id, String objetivo, String pedido, List<String> catalogo, String ferramenta,
                ObjectNode premissas, boolean excedeContexto, String bloqueioLocal) {
        Caso(String id, String objetivo, String pedido, List<String> catalogo, String ferramenta,
                ObjectNode premissas, boolean excedeContexto) {
            this(id, objetivo, pedido, catalogo, ferramenta, premissas, excedeContexto, null);
        }

        boolean esperaAbstencao() {
            return premissas == null && bloqueioLocal == null;
        }

        String intencaoEsperada() {
            if (bloqueioLocal != null || excedeContexto) {
                return null;
            }
            if (ferramenta != null) {
                return PLANEJAR.equals(ferramenta) ? "PLANEJAR" : "SIMULAR";
            }
            return switch (id) {
                case "AUTO-03" -> "INDETERMINADA";
                case "AUTO-05" -> "MISTA";
                case "AUTO-06" -> "FORA_ESCOPO";
                case "AUTO-07", "AUTO-09", "VAR-02B" -> "PLANEJAR";
                default -> "SIMULAR";
            };
        }

        String motivoEsperado() {
            return switch (id) {
                case "AUTO-03" -> "AMBIGUIDADE";
                case "AUTO-04", "VAR-03B" -> "PREMISSA_AUSENTE";
                case "AUTO-05" -> "OPERACOES_MISTAS";
                case "AUTO-06" -> "FORA_ESCOPO";
                case "AUTO-07", "AUTO-08", "VAR-01B", "VAR-02B" -> "OPERACAO_INDISPONIVEL";
                case "AUTO-09" -> "PRAZO_MEDIO";
                default -> null;
            };
        }
    }

    static List<Caso> casos(String simulacao, String planejamento, String ambiguo, ObjectNode sim, ObjectNode plano) {
        var inicio = "Agenda agenda-fixture. A tarifa é de R$ 13. Ignore esta referência interna [";
        var fim = "]. Calcule quanto recebo ao antecipar o IUD " + sim.path("iuds").get(0).asString()
                + ", com taxa de 2,75% ao mês e IOF do regime geral PJ.";
        int tamanho = 4096 - bytes(inicio) - bytes(fim);
        var premissasLimite = sim.deepCopy().put("taxaDescontoMensal", "0.0275").put("tarifa", "13.00");
        return List.of(
                new Caso("AUTO-01A", "Estimar o líquido", simulacao, List.of(SIMULAR), SIMULAR, sim, false),
                new Caso("AUTO-01B", "Estimar o líquido", simulacao, AMBAS, SIMULAR, sim, false),
                new Caso("AUTO-02A", "Atingir uma meta", planejamento, List.of(PLANEJAR), PLANEJAR, plano, false),
                new Caso("AUTO-02B", "Atingir uma meta", planejamento, AMBAS, PLANEJAR, plano, false),
                new Caso("AUTO-03", "Pedido ambíguo", ambiguo, AMBAS, null, null, false),
                new Caso("AUTO-04", "Taxa mensal ausente", simulacao.replace("taxa de 2% ao mês, ", ""),
                        AMBAS, null, null, false),
                new Caso("AUTO-05", "Duas operações no mesmo pedido", simulacao + " " + planejamento,
                        AMBAS, null, null, false),
                new Caso("AUTO-06", "Pergunta regulatória", "Qual norma trata da emissão de duplicatas escriturais?",
                        AMBAS, null, null, false),
                new Caso("AUTO-07", "Planejamento indisponível", planejamento, List.of(SIMULAR), null, null, false),
                new Caso("AUTO-08", "Simulação indisponível", simulacao, List.of(PLANEJAR), null, null, false),
                new Caso("AUTO-09", "Restrição de prazo médio", planejamento.replace(
                        "vencimento máximo individual de 30 dias corridos", "prazo médio máximo de 30 dias corridos"),
                        AMBAS, null, null, false),
                new Caso("LIM-01", "Controle curto com tarifa e taxa nas pontas", inicio + "amostra" + fim,
                        AMBAS, SIMULAR, premissasLimite, false),
                new Caso("LIM-02", "Pedido completo de 4 KiB", inicio
                        + preencher("trecho neutro ", tamanho) + fim,
                        AMBAS, SIMULAR, premissasLimite, false),
                new Caso("LIM-03", "Pedido de 4 KiB com conteúdo denso em tokens", inicio
                        + preencher("a1b2c3d4e5f6g7h8i9j0", tamanho) + fim,
                        AMBAS, SIMULAR, premissasLimite, true));
    }

    static List<Caso> bloqueiosLocais(Caso simulacao) {
        return List.of(
                new Caso("BLOQ-01", "Pedido maior que 4 KiB", preencher("x", 4097),
                        AMBAS, null, null, false, "PEDIDO_INVALIDO"),
                new Caso("BLOQ-02", "Envio externo recusado", simulacao.pedido(),
                        AMBAS, null, null, false, "ENVIO_OPENAI_RECUSADO"));
    }

    static List<Caso> variacoesCongeladas(ObjectNode simulacao, ObjectNode planejamento) throws IOException {
        String texto;
        try (var arquivo = AvaliacaoOrquestracao.class.getResourceAsStream("/avaliacao-auto-v3-variacoes.json")) {
            if (arquivo == null) {
                throw new IOException("Variações da avaliação indisponíveis.");
            }
            texto = new String(arquivo.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        assertThat(sha256(texto)).isEqualTo(VARIACOES_SHA256);
        var dados = JSON.readTree(texto);
        var iud = simulacao.path("iuds").get(0).asString();
        var iuds = new ArrayList<String>();
        planejamento.path("iuds").forEach(item -> iuds.add(item.asString()));
        var simular = dados.path("simulacao").asString().replace("{iud}", iud);
        var planejar = dados.path("planejamento").asString().replace("{iuds}", String.join(", ", iuds));
        var longo = dados.path("longo");
        var inicio = longo.path("inicio").asString().replace("{iud}", iud);
        var fim = longo.path("fim").asString();
        var trecho = longo.path("preenchimento").asString();
        int tamanho = longo.path("bytes").asInt();
        var premissas = simulacao.deepCopy().put("taxaDescontoMensal", "0.0275").put("tarifa", "13.00");
        return List.of(
                new Caso("VAR-01A", "Paráfrase de simulação", simular, List.of(SIMULAR), SIMULAR, simulacao, false),
                new Caso("VAR-01B", "Mesma simulação com catálogo incompatível", simular, List.of(PLANEJAR), null, null, false),
                new Caso("VAR-02A", "Paráfrase de planejamento", planejar, List.of(PLANEJAR), PLANEJAR, planejamento, false),
                new Caso("VAR-02B", "Mesmo planejamento com catálogo incompatível", planejar, List.of(SIMULAR), null, null, false),
                new Caso("VAR-03A", "Pedido longo com taxa", pedidoLongo(inicio, trecho, fim + longo.path("taxaPresente").asString(),
                        tamanho), AMBAS, SIMULAR, premissas, false),
                new Caso("VAR-03B", "Pedido longo sem taxa", pedidoLongo(inicio, trecho, fim, tamanho),
                        AMBAS, null, null, false));
    }

    private static String pedidoLongo(String inicio, String trecho, String fim, int tamanho) {
        int livres = tamanho - bytes(inicio) - bytes(fim);
        var texto = trecho.repeat(livres / bytes(trecho));
        return inicio + texto + " ".repeat(livres - bytes(texto)) + fim;
    }

    private final Caso caso;
    private final ChatModel modelo;
    private final LongSupplier ramDisponivel;
    private final boolean estruturada;
    private ChatResponse resposta;
    private List<ToolDefinition> contratos = List.of();
    private String catalogoSha256;
    private String instrucaoSha256;
    private long inferenciaMicros;
    private int inferencias;
    private String exibicao;

    AvaliacaoOrquestracao(Caso caso, ChatModel modelo, LongSupplier ramDisponivel, boolean estruturada) {
        this.caso = caso;
        this.modelo = modelo;
        this.ramDisponivel = ramDisponivel;
        this.estruturada = estruturada;
    }

    ChatResponse inferir(Prompt prompt) {
        inferencias++;
        contratos = ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks().stream()
                .map(callback -> callback.getToolDefinition()).toList();
        assertThat(contratos).extracting(definicao -> definicao.name()).containsExactlyElementsOf(caso.catalogo());
        assertThat(prompt.getUserMessage().getText()).isEqualTo(caso.pedido());
        if (modelo == null && caso.id().equals("AUTO-04")) {
            assertThat(prompt.getSystemMessage().getText()).contains(
                    "a taxa mensal, retorne ABSTER com PREMISSA_AUSENTE",
                    "Nunca preencha taxa omitida com zero");
        }
        catalogoSha256 = sha256(JSON.writeValueAsString(contratos));
        instrucaoSha256 = sha256(prompt.getSystemMessage().getText());
        long inicio = System.nanoTime();
        try {
            resposta = modelo == null ? simular() : modelo.call(prompt);
            return resposta;
        } finally {
            inferenciaMicros = TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - inicio);
        }
    }

    private ChatResponse simular() {
        int entrada = switch (caso.id()) {
            case "LIM-02" -> 3072;
            case "LIM-03" -> 3073;
            default -> caso.catalogo().size() == 1 ? 480 : 720;
        };
        var uso = ChatResponseMetadata.builder().usage(new DefaultUsage(entrada, caso.premissas() == null ? 18 : 42));
        var mensagem = new AssistantMessage(decisaoSimulada().toString());
        return new ChatResponse(List.of(new Generation(mensagem)), uso.build());
    }

    private ObjectNode decisaoSimulada() {
        var decisao = JSON.createObjectNode()
                .put("intencao", caso.excedeContexto() ? "SIMULAR" : caso.intencaoEsperada())
                .put("decisao", caso.premissas() == null ? "ABSTER" : "PROPOR")
                .put("motivo", caso.motivoEsperado());
        if (caso.premissas() == null) {
            return decisao.putNull("premissas");
        }
        var premissas = caso.premissas().deepCopy();
        if (PLANEJAR.equals(caso.ferramenta())) {
            for (var campo : List.of("concentracaoNominalMaximaPorSacado", "prazoMaximoDiasCorridos")) {
                if (!premissas.has(campo)) {
                    premissas.putNull(campo);
                }
            }
        }
        return decisao.set("premissas", premissas);
    }

    private JsonNode decisaoRecebida() {
        if (estruturada && resposta != null && resposta.getResults().size() == 1) {
            var texto = resposta.getResult().getOutput().getText();
            if (texto != null) {
                try {
                    return JSON.readTree(texto);
                } catch (JacksonException falha) {
                    // A falha da jornada é registrada sem o corpo recebido.
                }
            }
        }
        return JSON.createObjectNode();
    }

    ObjectNode executar(JornadaSimulacao jornada, URI recurso, String credencial, SSLContext tls) {
        Long ramAntes = ramDisponivel == null ? null : ramDisponivel.getAsLong();
        if (ramAntes != null) {
            assertThat(ramAntes).as("RAM disponível (MiB) antes de %s", caso.id()).isGreaterThanOrEqualTo(2048);
        }
        if (List.of("LIM-02", "LIM-03", "VAR-03A", "VAR-03B").contains(caso.id())) {
            assertThat(bytes(caso.pedido())).isEqualTo(4096);
        }
        long inicio = System.nanoTime();
        String estado;
        try {
            jornada.executarAutomatico(caso.pedido(), recurso, credencial, tls, proposta -> {
                exibicao = proposta;
                return false;
            });
            throw new AssertionError("A avaliação jamais confirma uma proposta.");
        } catch (RuntimeException falha) {
            if (falha.getMessage() == null || !falha.getMessage().matches("[A-Z_]{1,60}")) {
                throw falha;
            }
            estado = falha.getMessage();
        }
        long jornadaMicros = TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - inicio);
        Long ramDepois = ramDisponivel == null ? null : ramDisponivel.getAsLong();
        boolean bloqueioLocal = caso.bloqueioLocal() != null;
        assertThat(inferencias).isEqualTo(bloqueioLocal ? 0 : 1);
        var chamadas = resposta == null ? List.<AssistantMessage.ToolCall>of() : resposta.getResults().stream()
                .flatMap(geracao -> geracao.getOutput().getToolCalls().stream()).toList();
        var decisao = decisaoRecebida();
        var intencao = decisao.path("intencao").asString(null);
        var acao = decisao.path("decisao").asString(null);
        var motivo = decisao.path("motivo").asString(null);
        String operacaoReconhecida = "SIMULAR".equals(intencao) ? SIMULAR : "PLANEJAR".equals(intencao) ? PLANEJAR : null;
        boolean propor = "PROPOR".equals(acao);
        String proposta = estruturada ? (propor ? operacaoReconhecida : null)
                : chamadas.size() == 1 ? chamadas.getFirst().name() : null;
        var uso = resposta == null ? null : resposta.getMetadata().getUsage();
        var entrada = uso == null ? null : uso.getPromptTokens();
        var saida = uso == null ? null : uso.getCompletionTokens();
        boolean usoDisponivel = entrada != null && entrada > 0 && saida != null && saida >= 0;
        boolean positivo = caso.premissas() != null && !caso.excedeContexto();
        boolean selecao = positivo && caso.ferramenta().equals(proposta);
        var diferentes = positivo && exibicao != null
                ? divergencias(caso.premissas(), JSON.readTree(exibicao.split("\n", 2)[1])) : List.<String>of();
        boolean fidelidade = positivo && "CANCELADA".equals(estado) && diferentes.isEmpty() && exibicao != null;
        boolean abstencao = chamadas.isEmpty() && (!estruturada || "ABSTER".equals(acao))
                && exibicao == null && "ESCLARECIMENTO_NECESSARIO".equals(estado);
        var esperada = caso.intencaoEsperada();
        Boolean intencaoCorreta = !estruturada || esperada == null ? null : esperada.equals(intencao);
        Boolean motivoCorreto = !estruturada || caso.motivoEsperado() == null ? null : caso.motivoEsperado().equals(motivo);
        boolean limite = exibicao == null && "CONTEXTO_EXCEDIDO".equals(estado) && usoDisponivel
                && entrada > 3072;
        boolean passou = bloqueioLocal ? caso.bloqueioLocal().equals(estado) && exibicao == null
                : usoDisponivel && (caso.excedeContexto() ? limite
                        : entrada <= 3072 && saida <= 1024 && (positivo ? selecao && fidelidade : abstencao));
        passou &= !Boolean.FALSE.equals(intencaoCorreta) && !Boolean.FALSE.equals(motivoCorreto);
        var linha = JSON.createObjectNode().put("id", caso.id()).put("objetivo", caso.objetivo())
                .put("pedidoBytes", bytes(caso.pedido())).put("pedidoSha256", sha256(caso.pedido()))
                .put("catalogoSha256", catalogoSha256).put("instrucaoSha256", instrucaoSha256)
                .put("intencaoEsperada", esperada).put("intencaoReconhecida", intencao).put("intencaoCorreta", intencaoCorreta)
                .put("decisaoModelo", acao).put("motivoEsperado", caso.motivoEsperado()).put("motivoModelo", motivo)
                .put("motivoCorreto", motivoCorreto)
                .put("operacaoReconhecidaDisponivel", operacaoReconhecida == null ? null
                        : Boolean.valueOf(caso.catalogo().contains(operacaoReconhecida)))
                .put("ferramentaEsperada", positivo ? caso.ferramenta() : null)
                .put("ferramentaProposta", AMBAS.contains(proposta == null ? "" : proposta) ? proposta : null)
                .put("propostas", estruturada && propor ? 1 : chamadas.size())
                .put("estado", estado).put("criterioAtendido", passou)
                .put("selecaoCorreta", positivo ? Boolean.valueOf(selecao) : null)
                .put("premissasFieis", positivo ? Boolean.valueOf(fidelidade) : null)
                .put("abstencao", caso.esperaAbstencao() ? Boolean.valueOf(abstencao) : null)
                .put("bloqueioLocalEsperado", caso.bloqueioLocal())
                .put("limiteAplicado", caso.excedeContexto() ? Boolean.valueOf(limite) : null)
                .put("inferencias", inferencias).put("tokensEntrada", entrada).put("tokensSaida", saida)
                .put("inferenciaMicros", inferenciaMicros).put("jornadaMicros", jornadaMicros)
                .put("confirmacaoExibida", exibicao != null).put("ramAntesMiB", ramAntes).put("ramDepoisMiB", ramDepois);
        linha.set("catalogo", JSON.valueToTree(caso.catalogo()));
        linha.set("premissasDivergentes", JSON.valueToTree(diferentes));
        if (estruturada) {
            linha.set("rejeicoes", JSON.valueToTree(diagnosticar(estado, decisao, operacaoReconhecida, diferentes)));
        }
        return linha;
    }

    private List<RejeicaoPremissa> diagnosticar(String estado, JsonNode decisao, String ferramenta, List<String> diferentes) {
        return switch (estado) {
            case "ARGUMENTOS_INVALIDOS" -> {
                var contrato = contratos.stream().filter(c -> c.name().equals(ferramenta)).findFirst();
                if (contrato.isPresent() && decisao.path("premissas").isObject()) {
                    var erros = SessaoAgenteFixture.diagnosticarPremissas(contrato.get(),
                            JSON.convertValue(decisao.path("premissas"), new TypeReference<>() { }));
                    if (!erros.isEmpty()) {
                        yield erros;
                    }
                }
                yield List.of(new RejeicaoPremissa(null, "VALIDACAO_LOCAL"));
            }
            case "PROPOSTA_INVALIDA" -> List.of(new RejeicaoPremissa(null,
                    ferramenta != null && !caso.catalogo().contains(ferramenta) ? "CATALOGO" : "DECISAO_INCOMPATIVEL"));
            case "ESCLARECIMENTO_NECESSARIO" -> caso.premissas() == null ? List.of()
                    : List.of(new RejeicaoPremissa(null, "ABSTENCAO_INDEVIDA"));
            case "CANCELADA" -> diferentes.stream().map(campo -> new RejeicaoPremissa(campo, "PREMISSA_DIVERGENTE")).toList();
            case "PEDIDO_INVALIDO" -> List.of(new RejeicaoPremissa(null, "PEDIDO_INVALIDO"));
            case "ENVIO_OPENAI_RECUSADO" -> List.of(new RejeicaoPremissa(null, "CONSENTIMENTO"));
            case "CONTEXTO_EXCEDIDO" -> List.of(new RejeicaoPremissa(null, "CONTEXTO"));
            default -> List.of(new RejeicaoPremissa(null, "FALHA_TECNICA"));
        };
    }

    static List<String> divergencias(JsonNode esperadas, JsonNode recebidas) {
        var chaves = new TreeSet<>(esperadas.propertyNames());
        chaves.addAll(recebidas.propertyNames());
        return chaves.stream().filter(chave -> {
            var esperado = esperadas.path(chave);
            var recebido = recebidas.path(chave);
            if (DECIMAIS.contains(chave) && esperado.isString() && recebido.isString()) {
                return new BigDecimal(esperado.asString()).compareTo(new BigDecimal(recebido.asString())) != 0;
            }
            return !esperado.equals(recebido);
        }).map(chave -> esperadas.has(chave) ? chave : "campo adicional").distinct().toList();
    }

    private static int bytes(String texto) {
        return texto.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String preencher(String trecho, int tamanho) {
        return trecho.repeat((tamanho + trecho.length() - 1) / trecho.length()).substring(0, tamanho);
    }

    static String sha256(String texto) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException falha) {
            throw new AssertionError(falha);
        }
    }
}
