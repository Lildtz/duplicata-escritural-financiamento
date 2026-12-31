package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Function;
import javax.net.ssl.SSLContext;

import br.com.duplicataescritural.agente.MetricasInferencia.MotivoBloqueio;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import static br.com.duplicataescritural.agente.ClienteMcpFinanciamento.PLANEJAR;
import static br.com.duplicataescritural.agente.ClienteMcpFinanciamento.SIMULAR;

public final class JornadaSimulacao {
    static final int MAX_PEDIDO_BYTES = 4096;
    static final int JANELA_CONTEXTO = 4096;
    private static final int MAX_PREMISSAS_SESSAO_BYTES = 2048;
    static final int MAX_TOKENS = 1024;
    static final String PRAZO_INTERPRETACAO = "prazoInterpretacao";
    private static final Duration LIMITE_DESCOBERTA_INTERPRETACAO = Duration.ofSeconds(30);
    private static final Duration LIMITE_MCP = Duration.ofSeconds(23);
    private static final Duration LIMITE_ATIVO = Duration.ofSeconds(70);
    private static final TypeRef<Map<String, Object>> OBJETO = new TypeRef<>() { };
    private static final Set<String> CAMPOS_FALHA = Set.of("estado", "codigo", "mensagem");
    private static final String INSTRUCOES = """
            Interprete um pedido independente de simulação de desconto. Proponha uma única chamada da ferramenta
            somente se todas as premissas obrigatórias estiverem explícitas neste pedido: Agenda, IUDs, taxa de
            desconto mensal, enquadramento do IOF e tarifa informada ou declarada desconhecida.
            Se faltar qualquer premissa, inclusive a taxa mensal, peça a informação faltante em texto, sem chamada
            de ferramenta. Não invente valores, não assuma taxa padrão e não reutilize premissas de outros pedidos.
            Se houver ambiguidade ou a solicitação estiver fora do escopo, não proponha chamada.
            Preserve os IUDs como texto. Converta a porcentagem mensal informada em fração decimal textual.
            Use tarifa nula somente quando declarada desconhecida.
            """;
    private static final String INSTRUCOES_RETOMADA = """
            Interprete uma retomada de simulação de desconto. Proponha somente uma chamada da ferramenta fornecida.
            A mensagem contém pedido e premissasAnteriores. Preserve exatamente referenciaAgenda e a lista ordenada iuds.
            Altere apenas taxaDescontoMensal, enquadramentoIof ou tarifa quando o pedido trouxer a nova premissa explícita.
            Converta a porcentagem mensal informada em fração decimal textual. Preserve null como tarifa desconhecida.
            Se o pedido mudar o recorte, for ambíguo ou exigir dados atuais fora do contrato, não proponha chamada.
            """;
    private static final String INSTRUCOES_PLANEJAMENTO = """
            Interprete um pedido de planejamento de financiamento com uma única fotografia de Agenda.
            Proponha uma única chamada somente com Agenda, 1 a 10 IUDs explícitos, meta líquida mínima em BRL,
            taxa mensal explícita, regime de IOF suportado e tarifa explícita, inclusive zero.
            Preserve IUDs como texto. Converta a taxa mensal percentual em fração decimal textual.
            Mantenha a concentração máxima como percentual textual e o prazo individual em dias corridos inteiros.
            Inclua tetos somente quando informados. Se houver ambiguidade, faltar premissa obrigatória,
            pedirem prazo médio, outra modalidade ou dados fora do recorte, não proponha chamada.
            """;
    private static final String INSTRUCOES_AUTOMATICAS = """
            Antes de chamar qualquer ferramenta, confira se há uma única intenção financeira e se cada premissa
            obrigatória está afirmada no pedido. Se faltar uma premissa, responda em texto pedindo o dado e encerre
            sem chamada de ferramenta. Os campos obrigatórios do schema não autorizam completar lacunas.
            Se o pedido informa Agenda, IUDs, IOF e tarifa, mas omite a taxa mensal, pergunte qual é a taxa mensal.
            Nunca preencha taxa omitida com zero, taxa usual, exemplo ou valor aproximado. Zero só é válido quando
            o pedido informa explicitamente que a taxa é zero ou que não há desconto.
            Simule o desconto das Duplicatas indicadas quando o pedido
            for calcular o líquido delas. Planeje quando o pedido for compor uma seleção para uma meta líquida
            mínima em BRL. Se a ferramenta adequada não estiver disponível, não proponha outra.
            Exija Agenda, IUDs, taxa mensal e regime de IOF explícitos. Preserve IUDs como texto e converta a
            taxa percentual mensal em fração decimal textual. Exija tarifa explícita, inclusive zero. Em
            simulação, aceite tarifa nula somente se declarada desconhecida. Em planejamento, inclua apenas
            tetos informados, concentração em percentual textual e prazo individual em dias corridos inteiros.
            Responda somente em texto, sem chamada, se houver ambiguidade, duas operações, prazo médio,
            ferramenta adequada indisponível ou pedido fora do escopo, inclusive consulta regulatória.
            Se houver pedido de simular as Duplicatas indicadas e também de escolher uma composição para uma meta,
            peça que a pessoa escolha uma operação. Se houver prazo médio, não transforme em prazo de cada item.
            Quando todas as condições forem atendidas, proponha exatamente uma ferramenta. Use apenas o pedido atual.
            """;
    private static final List<String> CAMPOS_PREMISSAS =
            List.of("referenciaAgenda", "iuds", "taxaDescontoMensal", "enquadramentoIof", "tarifa");

    private final ChatModel modelo;
    private final LongSupplier nanoTempo;
    private final MetricasInferencia metricas;
    private final Predicate<Pedido> confirmarEnvioOpenAi;

    public JornadaSimulacao(ChatModel modelo) {
        this(modelo, System::nanoTime);
    }

    JornadaSimulacao(ChatModel modelo, LongSupplier nanoTempo) {
        this(modelo, nanoTempo, MetricasInferencia.DESATIVADAS);
    }

    JornadaSimulacao(ChatModel modelo, LongSupplier nanoTempo, MetricasInferencia metricas) {
        this(modelo, nanoTempo, metricas, null);
    }

    JornadaSimulacao(ChatModel modelo, LongSupplier nanoTempo, MetricasInferencia metricas,
            Predicate<Pedido> confirmarEnvioOpenAi) {
        this.modelo = modelo;
        this.nanoTempo = nanoTempo;
        this.metricas = metricas;
        this.confirmarEnvioOpenAi = confirmarEnvioOpenAi;
    }

    public String executar(String pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar) {
        return executarTurno(new Pedido(pedido, null), recurso, token, tls, confirmar).resposta();
    }

    public String planejar(String pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar) {
        return executarTurno(new Pedido(pedido, null), recurso, token, tls, confirmar, PLANEJAR).resposta();
    }

    public String executarAutomatico(String pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar) {
        return executarTurno(new Pedido(pedido, null), recurso, token, tls, confirmar, null).resposta();
    }

    Turno executarTurno(Pedido pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar) {
        return executarTurno(pedido, recurso, token, tls, confirmar, SIMULAR);
    }

    Turno executarTurno(Pedido pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar,
            String ferramentaSolicitada) {
        return medirJornada("turno", etapa -> {
            try (var sessao = new ClienteMcpFinanciamento().abrir(recurso, token, tls)) {
                return processarTurno(pedido, sessao, token, confirmar, etapa, ferramentaSolicitada);
            }
        });
    }

    String executar(String pedido, ClienteMcpFinanciamento.Sessao sessao, Predicate<String> confirmar) {
        return executarTurno(new Pedido(pedido, null), sessao, confirmar).resposta();
    }

    String planejar(String pedido, ClienteMcpFinanciamento.Sessao sessao, Predicate<String> confirmar) {
        return medirJornada("turno",
                etapa -> processarTurno(new Pedido(pedido, null), sessao, null, confirmar, etapa, PLANEJAR)).resposta();
    }

    String executarAutomatico(String pedido, ClienteMcpFinanciamento.Sessao sessao, Predicate<String> confirmar) {
        return medirJornada("turno",
                etapa -> processarTurno(new Pedido(pedido, null), sessao, null, confirmar, etapa, null)).resposta();
    }

    Turno executarTurno(Pedido pedido, ClienteMcpFinanciamento.Sessao sessao, Predicate<String> confirmar) {
        return medirJornada("turno", etapa -> processarTurno(pedido, sessao, null, confirmar, etapa, SIMULAR));
    }

    Preparada prepararWeb(Pedido pedido, ClienteMcpFinanciamento.Sessao sessao, String token) {
        return medirJornada("preparacao_web", etapa -> {
            if (pedido.texto().contains(token)) {
                throw new Falha("CREDENCIAL_NO_PEDIDO");
            }
            var preparada = preparar(pedido, sessao, token, null, true);
            etapa.resultado("sucesso");
            return preparada;
        });
    }

    Turno executarWeb(Preparada preparada, ClienteMcpFinanciamento.Sessao sessao) {
        return medirJornada("execucao_web", etapa -> {
            long inicio = nanoTempo.getAsLong() - preparada.tempoAtivo();
            try (var confirmacao = metricas.etapa("financeira", "confirmacao")) {
                confirmacao.resultado("confirmada");
            }
            var limiteMcp = inicio + Math.min(LIMITE_ATIVO.toNanos(),
                    preparada.tempoAtivo() + LIMITE_MCP.toNanos());
            var redescobertos = sessao.descobrirCatalogo(() -> prazoMcpWeb(limiteMcp).toNanos());
            // A descoberta já compara os schemas de cada ferramenta com os contratos locais.
            if (!preparada.contratos().keySet().equals(redescobertos.keySet())) {
                throw new ClienteMcpFinanciamento.ContratoIncompativel("O catálogo MCP mudou após a revisão.");
            }
            return consultar(preparada, sessao, etapa, inicio, prazoMcpWeb(limiteMcp), true);
        });
    }

    void cancelarWeb() {
        try (var confirmacao = metricas.etapa("financeira", "confirmacao")) {
            confirmacao.resultado("cancelada");
        }
        metricas.bloqueio(MotivoBloqueio.CONFIRMACAO_CANCELADA);
    }

    private Duration prazoMcpWeb(long limite) {
        var saldo = limite - nanoTempo.getAsLong();
        if (saldo <= 0) {
            throw new Falha("TEMPO_MCP_ESGOTADO");
        }
        return Duration.ofNanos(saldo);
    }

    private <T> T medirJornada(String nome, Function<MetricasInferencia.Etapa, T> executar) {
        try (var etapa = metricas.etapa("financeira", nome)) {
            try {
                return executar.apply(etapa);
            } catch (Falha falha) {
                etapa.resultado(falha.resultadoTelemetria);
                var motivo = switch (falha.getMessage()) {
                    case "ESCLARECIMENTO_NECESSARIO", "PROPOSTA_INVALIDA", "RETOMADA_INVALIDA" ->
                            "abstencao".equals(falha.resultadoTelemetria)
                            ? MotivoBloqueio.ABSTENCAO : MotivoBloqueio.PROPOSTA_INVALIDA;
                    case "ARGUMENTOS_INVALIDOS" -> MotivoBloqueio.ARGUMENTOS_INVALIDOS;
                    case "RECORTE_ALTERADO" -> MotivoBloqueio.RECORTE_ALTERADO;
                    case "RESPOSTA_MCP_INVALIDA" -> MotivoBloqueio.RESPOSTA_MCP_INVALIDA;
                    case "CANCELADA" -> MotivoBloqueio.CONFIRMACAO_CANCELADA;
                    case "ENVIO_OPENAI_RECUSADO" -> MotivoBloqueio.ENVIO_EXTERNO_RECUSADO;
                    case "CREDENCIAL_NO_PEDIDO" -> MotivoBloqueio.CREDENCIAL_NO_PEDIDO;
                    default -> null;
                };
                if (motivo != null) {
                    metricas.bloqueio(motivo);
                }
                throw falha;
            } catch (ClienteMcpFinanciamento.ContratoIncompativel falha) {
                metricas.bloqueio(MotivoBloqueio.CONTRATO_MCP_INCOMPATIVEL);
                throw falha;
            } catch (RuntimeException | Error falha) {
                etapa.resultado("falha");
                throw falha;
            }
        }
    }

    private Turno processarTurno(Pedido pedido, ClienteMcpFinanciamento.Sessao sessao, String tokenMcp,
            Predicate<String> confirmar, MetricasInferencia.Etapa turno, String ferramentaSolicitada) {
        var preparada = preparar(pedido, sessao, tokenMcp, ferramentaSolicitada, false);
        confirmar(preparada, confirmar);
        long inicio = nanoTempo.getAsLong() - preparada.tempoAtivo();
        return consultar(preparada, sessao, turno, inicio, restante(inicio, LIMITE_MCP), !preparada.automatico());
    }

    private Preparada preparar(Pedido pedido, ClienteMcpFinanciamento.Sessao sessao, String tokenMcp,
            String ferramentaSolicitada, boolean web) {
        validarPedido(pedido.texto());
        boolean retomada = pedido.premissasAnteriores() != null;
        boolean automatico = ferramentaSolicitada == null && !retomada;
        if (automatico && pedidoEstruturado(pedido.texto())) {
            throw new Falha("PEDIDO_INVALIDO");
        }
        boolean planejamentoExplicito = PLANEJAR.equals(ferramentaSolicitada);
        var anteriores = retomada ? objeto(pedido.premissasAnteriores()) : Map.<String, Object>of();
        var entrada = retomada ? json(Map.of("pedido", pedido.texto(), "premissasAnteriores", anteriores)) : pedido.texto();
        if (retomada && entrada.getBytes(StandardCharsets.UTF_8).length > MAX_PEDIDO_BYTES) {
            throw new Falha("CONTEXTO_EXCEDIDO");
        }
        boolean estruturado = planejamentoExplicito && pedidoEstruturado(entrada);
        boolean envioExterno = !estruturado && confirmarEnvioOpenAi != null;
        if (envioExterno) {
            try (var etapa = metricas.etapa("financeira", "envio_externo")) {
                if (tokenMcp != null && (pedido.texto().contains(tokenMcp) || entrada.contains(tokenMcp))) {
                    etapa.resultado("credencial_bloqueada");
                    throw new Falha("CREDENCIAL_NO_PEDIDO");
                }
                if (!confirmarEnvioOpenAi.test(pedido)) {
                    etapa.resultado("recusado");
                    throw new Falha("ENVIO_OPENAI_RECUSADO");
                }
                etapa.resultado("autorizado");
            }
        }
        long inicio = nanoTempo.getAsLong();
        var contratos = planejamentoExplicito ? Map.of(PLANEJAR, ClienteMcpFinanciamento.contratoPlanejamentoLocal())
                : descobrir(sessao, ferramentaSolicitada, inicio);
        var contratosModelo = contratos;
        if (web && retomada) {
            if (!contratos.containsKey(SIMULAR)) {
                throw new ClienteMcpFinanciamento.ContratoIncompativel("Simulação indisponível na retomada.");
            }
            contratosModelo = Map.of(SIMULAR, contratos.get(SIMULAR));
        }

        Map<String, Object> argumentos;
        String apresentacao;
        String ferramenta;
        boolean planejamento;
        List<String> reaproveitadas = List.of();
        try (var etapa = metricas.etapa("financeira", "interpretacao")) {
            try {
                var proposta = estruturado ? new Proposta(PLANEJAR, objeto(entrada))
                        : interpretar(entrada, retomada, contratosModelo, inicio, envioExterno, automatico);
                ferramenta = proposta.ferramenta();
                var contrato = contratos.get(ferramenta);
                argumentos = proposta.argumentos();
                planejamento = PLANEJAR.equals(ferramenta);
                if (!McpJsonDefaults.getSchemaValidator().validate(
                        objeto(contrato.entrada().inputSchema()), argumentos).valid()) {
                    throw new Falha("ARGUMENTOS_INVALIDOS");
                }
                if (planejamento) {
                    ValidacaoPlanejamento.validarPedido(argumentos);
                }
                // Congelar a coleção antes de exibir e enviar a mesma proposta.
                argumentos = fixarArgumentos(argumentos, planejamento);
                var premissas = json(argumentos);
                if (retomada) {
                    reaproveitadas = camposReaproveitados(anteriores, argumentos);
                    apresentacao = premissas + "\nPremissas reaproveitadas: " + String.join(", ", reaproveitadas) + ".";
                } else if (automatico) {
                    var operacao = planejamento ? "Planejar financiamento" : "Simular desconto";
                    apresentacao = "Operação proposta — " + operacao + "\n" + premissas;
                } else {
                    apresentacao = premissas;
                }
                etapa.resultado("sucesso");
            } catch (Falha falha) {
                etapa.resultado(falha.resultadoTelemetria);
                throw falha;
            }
        }

        if (planejamentoExplicito) {
            contratos = descobrir(sessao, PLANEJAR, inicio);
        }
        long concluida = nanoTempo.getAsLong();
        exigirPrazoInterpretacao(inicio, concluida);
        return new Preparada(ferramenta, argumentos, apresentacao, Map.copyOf(contratos), automatico, concluida - inicio,
                reaproveitadas);
    }

    private void confirmar(Preparada preparada, Predicate<String> confirmar) {
        try (var etapa = metricas.etapa("financeira", "confirmacao")) {
            if (!confirmar.test(preparada.apresentacao())) {
                etapa.resultado("cancelada");
                throw new Falha("CANCELADA");
            }
            etapa.resultado("confirmada");
        }
    }

    private Turno consultar(Preparada preparada, ClienteMcpFinanciamento.Sessao sessao,
            MetricasInferencia.Etapa turno, long inicio, Duration prazo, boolean reterSimulacao) {
        var ferramenta = preparada.ferramenta();
        var argumentos = preparada.argumentos();
        var contrato = preparada.contratos().get(ferramenta);
        boolean planejamento = PLANEJAR.equals(ferramenta);
        CallToolResult resposta;
        Map<?, ?> dados;
        try (var etapa = metricas.etapa("financeira", "mcp_chamada")) {
            try {
                resposta = planejamento ? sessao.chamar(ferramenta, argumentos, prazo) : sessao.simular(argumentos, prazo);
            } catch (RuntimeException falha) {
                var encerramento = new Falha(reactor.core.Exceptions.unwrap(falha) instanceof TimeoutException
                        || falha.getCause() instanceof TimeoutException ? "TEMPO_MCP_ESGOTADO" : "FALHA_MCP");
                etapa.resultado(encerramento.resultadoTelemetria);
                throw encerramento;
            }
            try {
                dados = validarResposta(resposta, contrato.saida(), argumentos, planejamento);
            } catch (Falha falha) {
                etapa.resultado("falha");
                throw falha;
            }
            etapa.resultado(Boolean.TRUE.equals(resposta.isError()) ? "rejeitada" : "sucesso");
        }
        var resultado = json(dados);
        restante(inicio, LIMITE_ATIVO);
        if (planejamento || !reterSimulacao) {
            turno.resultado(Boolean.TRUE.equals(resposta.isError()) ? "rejeitada" : "sucesso");
            return new Turno(resultado, null, false, dados);
        }
        if (Boolean.TRUE.equals(resposta.isError())) {
            turno.resultado("rejeitada");
            return new Turno(resultado, null, !"PARAMETROS_INVALIDOS".equals(dados.get("codigo")), dados);
        }
        var retidas = new LinkedHashMap<String, Object>();
        for (var campo : CAMPOS_PREMISSAS) {
            if (argumentos.containsKey(campo)) {
                retidas.put(campo, argumentos.get(campo));
            }
        }
        var memoria = json(retidas);
        turno.resultado("sucesso");
        return new Turno(resultado,
                memoria.getBytes(StandardCharsets.UTF_8).length <= MAX_PREMISSAS_SESSAO_BYTES ? memoria : null, true, dados);
    }

    private Map<String, ClienteMcpFinanciamento.ContratoSimulacao> descobrir(ClienteMcpFinanciamento.Sessao sessao,
            String ferramenta, long inicio) {
        try (var etapa = metricas.etapa("financeira", "mcp_descoberta")) {
            try {
                LongSupplier restante = () -> exigirPrazoInterpretacao(inicio, nanoTempo.getAsLong());
                var contratos = ferramenta == null ? sessao.descobrirCatalogo(restante)
                        : Map.of(ferramenta, sessao.descobrir(ferramenta, restante));
                etapa.resultado("sucesso");
                return contratos;
            } catch (Falha falha) {
                etapa.resultado(falha.resultadoTelemetria);
                throw falha;
            }
        }
    }

    static boolean pedidoEstruturado(String pedido) {
        return pedido != null && pedido.stripLeading().startsWith("{");
    }

    static void validarPedido(String pedido) {
        if (pedido == null || pedido.isBlank() || pedido.getBytes(StandardCharsets.UTF_8).length > MAX_PEDIDO_BYTES) {
            throw new Falha("PEDIDO_INVALIDO");
        }
    }

    private Proposta interpretar(String pedido, boolean retomada,
            Map<String, ClienteMcpFinanciamento.ContratoSimulacao> contratos, long inicio,
            boolean envioExterno, boolean automatico) {
        var descricoes = contratos.keySet().stream().sorted()
                .map(nome -> somenteDescricao(contratos.get(nome).entrada())).toList();
        LongSupplier prazoRestante = () -> exigirPrazoInterpretacao(inicio, nanoTempo.getAsLong());
        var opcoes = ToolCallingChatOptions.builder().toolCallbacks(descricoes).maxTokens(MAX_TOKENS)
                .toolContext(PRAZO_INTERPRETACAO, prazoRestante);
        if (envioExterno) {
            opcoes.toolContext(ConfiguracaoOpenAi.ENVIO_AUTORIZADO, true);
        }
        boolean estruturada = automatico && envioExterno;
        if (estruturada) {
            opcoes.toolContext(ConfiguracaoOpenAi.DECISAO_ESTRUTURADA, true);
        }
        var instrucoes = estruturada ? DecisaoAutomatica.INSTRUCOES
                : automatico ? INSTRUCOES_AUTOMATICAS : contratos.containsKey(PLANEJAR)
                ? INSTRUCOES_PLANEJAMENTO : retomada ? INSTRUCOES_RETOMADA : INSTRUCOES;
        var prompt = new Prompt(List.of(new SystemMessage(instrucoes), new UserMessage(pedido)), opcoes.build());
        var tarefa = new FutureTask<>(() -> modelo.call(prompt));
        exigirPrazoInterpretacao(inicio, nanoTempo.getAsLong());
        try {
            Thread.startVirtualThread(tarefa);
            var resposta = tarefa.get(exigirPrazoInterpretacao(inicio, nanoTempo.getAsLong()), TimeUnit.NANOSECONDS);
            if (!estruturada && resposta != null && resposta.getResults().isEmpty()) {
                throw new Falha(automatico ? "ESCLARECIMENTO_NECESSARIO" : "PROPOSTA_INVALIDA", "abstencao");
            }
            if (resposta == null || resposta.getResults().size() != 1) {
                throw new Falha("PROPOSTA_INVALIDA");
            }
            var uso = resposta.getMetadata().getUsage();
            var chamadas = resposta.getResult().getOutput().getToolCalls();
            var tokensEntrada = uso == null ? null : uso.getPromptTokens();
            if ((automatico && (tokensEntrada == null || tokensEntrada <= 0))
                    || ((automatico || retomada) && tokensEntrada != null
                    && tokensEntrada > JANELA_CONTEXTO - MAX_TOKENS)) {
                throw new Falha("CONTEXTO_EXCEDIDO");
            }
            if (estruturada) {
                var texto = resposta.getResult().getOutput().getText();
                if (!chamadas.isEmpty() || texto == null || texto.getBytes(StandardCharsets.UTF_8).length > 16 * 1024
                        || uso.getCompletionTokens() == null || uso.getCompletionTokens() > MAX_TOKENS) {
                    throw new Falha("PROPOSTA_INVALIDA");
                }
                return resolverDecisao(DecisaoAutomatica.ler(objeto(texto)), contratos);
            }
            if (chamadas.isEmpty()) {
                var codigo = automatico ? "ESCLARECIMENTO_NECESSARIO"
                        : retomada ? "RETOMADA_INVALIDA" : "PROPOSTA_INVALIDA";
                throw new Falha(codigo, "abstencao");
            }
            if ((uso != null && uso.getCompletionTokens() != null && uso.getCompletionTokens() > MAX_TOKENS)
                    || chamadas.size() != 1 || !"function".equals(chamadas.getFirst().type())
                    || chamadas.getFirst().name() == null || !contratos.containsKey(chamadas.getFirst().name())) {
                throw new Falha("PROPOSTA_INVALIDA");
            }
            var chamada = chamadas.getFirst();
            var argumentos = chamada.arguments();
            if (argumentos == null || argumentos.getBytes(StandardCharsets.UTF_8).length > 16 * 1024) {
                throw new Falha("ARGUMENTOS_INVALIDOS");
            }
            return new Proposta(chamada.name(), objeto(argumentos));
        } catch (TimeoutException falha) {
            throw new Falha("TEMPO_MODELO_ESGOTADO");
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new Falha("INTERROMPIDA");
        } catch (java.util.concurrent.ExecutionException falha) {
            throw new Falha(retomada ? "FALHA_MODELO_RETOMADA" : "FALHA_MODELO");
        } finally {
            tarefa.cancel(true);
        }
    }

    private static Proposta resolverDecisao(DecisaoAutomatica decisao,
            Map<String, ClienteMcpFinanciamento.ContratoSimulacao> contratos) {
        var ferramenta = decisao.ferramenta();
        boolean disponivel = ferramenta != null && contratos.containsKey(ferramenta);
        if (decisao.abstencaoValida(disponivel)) {
            throw new Falha("ESCLARECIMENTO_NECESSARIO", "abstencao");
        }
        if (!disponivel || !"PROPOR".equals(decisao.decisao()) || decisao.motivo() != null || decisao.premissas() == null) {
            throw new Falha("PROPOSTA_INVALIDA");
        }
        var contrato = DecisaoAutomatica.schemaEntrada(contratos.get(ferramenta).entrada());
        return new Proposta(ferramenta, DecisaoAutomatica.argumentosMcp(decisao.premissas(), contrato));
    }

    private static ToolCallback somenteDescricao(ToolDefinition definicao) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definicao;
            }

            @Override
            public String call(String argumentos) {
                throw new UnsupportedOperationException("A execução depende de confirmação local.");
            }
        };
    }

    private static List<String> camposReaproveitados(Map<String, Object> anteriores, Map<String, Object> argumentos) {
        if (anteriores.get("referenciaAgenda") == null || anteriores.get("iuds") == null
                || !Objects.equals(anteriores.get("referenciaAgenda"), argumentos.get("referenciaAgenda"))
                || !Objects.equals(anteriores.get("iuds"), argumentos.get("iuds"))) {
            throw new Falha("RECORTE_ALTERADO");
        }
        return CAMPOS_PREMISSAS.stream()
                .filter(campo -> anteriores.containsKey(campo) && argumentos.containsKey(campo)
                        && Objects.equals(anteriores.get(campo), argumentos.get(campo)))
                .toList();
    }

    private static Map<String, Object> fixarArgumentos(Map<String, Object> argumentos, boolean planejamento) {
        var proposta = new LinkedHashMap<String, Object>();
        var campos = planejamento ? argumentos.keySet() : CAMPOS_PREMISSAS;
        for (var campo : campos) {
            if (argumentos.containsKey(campo)) {
                var valor = argumentos.get(campo);
                proposta.put(campo, valor instanceof List<?> lista ? List.copyOf(lista) : valor);
            }
        }
        return Collections.unmodifiableMap(proposta);
    }

    private static Map<?, ?> validarResposta(CallToolResult resposta, Map<String, Object> schema,
            Map<String, Object> argumentos, boolean planejamento) {
        if (resposta == null || !(resposta.structuredContent() instanceof Map<?, ?> dados)
                || !McpJsonDefaults.getSchemaValidator().validate(schema, dados).valid()
                || !(dados.get("estado") instanceof String estado)) {
            throw new Falha("RESPOSTA_MCP_INVALIDA");
        }
        boolean erro = Boolean.TRUE.equals(resposta.isError());
        boolean coerente = planejamento && !erro ? !"FALHA".equals(estado) : switch (estado) {
            case "FALHA" -> erro && dados.keySet().equals(CAMPOS_FALHA);
            case "CALCULADA" -> !erro && dados.containsKey("desconto") && dados.containsKey("custos")
                    && !dados.containsKey("impedimentos");
            case "INDETERMINADA", "IMPEDIDA" -> !erro && dados.containsKey("impedimentos")
                    && !dados.containsKey("desconto") && !dados.containsKey("custos");
            case "SEM_ITENS" -> !erro && !dados.containsKey("desconto") && !dados.containsKey("custos")
                    && !dados.containsKey("impedimentos");
            default -> false;
        };
        if (!coerente) {
            throw new Falha("RESPOSTA_MCP_INVALIDA");
        }
        if (erro) {
            String codigo = (String) dados.get("codigo");
            var mensagem = switch (codigo) {
                case "AGENDA_INACESSIVEL" -> "Agenda indisponível para esta solicitação.";
                case "PARAMETROS_INVALIDOS" -> planejamento ? "Argumentos incompatíveis com o contrato de planejamento."
                        : "Argumentos incompatíveis com o contrato da ferramenta.";
                case "ESCOPO_INSUFICIENTE" -> {
                    if (!planejamento) {
                        throw new Falha("RESPOSTA_MCP_INVALIDA");
                    }
                    yield "Escopo insuficiente para esta ferramenta.";
                }
                case "NAO_DISPONIVEL" -> "A fotografia da Agenda ainda não está disponível.";
                case "LIMITE_ATINGIDO" -> "O orçamento da consulta RDE foi atingido.";
                case "AUTENTICACAO_REJEITADA", "CONFLITO", "TIMEOUT", "INDISPONIVEL", "ERRO_REMOTO",
                        "RESPOSTA_INCOMPATIVEL" -> "A consulta RDE falhou.";
                default -> throw new Falha("RESPOSTA_MCP_INVALIDA");
            };
            return Map.of("estado", "FALHA", "codigo", codigo, "mensagem", mensagem);
        }
        if (planejamento) {
            ValidacaoPlanejamento.validarResposta(dados, argumentos);
            return dados;
        }
        if (!dados.containsKey("fotografia") || !dados.containsKey("exclusoes")
                || dados.containsKey("codigo") || dados.containsKey("mensagem")
                || !Objects.equals(dados.get("referenciaAgenda"), argumentos.get("referenciaAgenda"))) {
            throw new Falha("RESPOSTA_MCP_INVALIDA");
        }
        var iuds = (List<?>) argumentos.get("iuds");
        var selecionadas = iudsDaResposta(dados.get("selecionadas"), iuds);
        var exclusoes = iudsDaResposta(dados.get("exclusoes"), iuds);
        var impedimentos = iudsDaResposta(dados.get("impedimentos"), iuds);
        boolean selecaoConcluida = dados.containsKey("selecionadas");
        boolean exclusaoIndeterminada = ((List<?>) dados.get("exclusoes")).stream()
                .anyMatch(item -> "INDETERMINADO".equals(((Map<?, ?>) item).get("motivo")));
        var recorte = new HashSet<>(selecionadas);
        recorte.addAll(exclusoes);
        // Na indeterminação nominal, a API omite as selecionadas e publica só as exclusões.
        boolean recorteValido = selecaoConcluida
                ? !exclusaoIndeterminada && Collections.disjoint(selecionadas, exclusoes) && recorte.size() == iuds.size()
                : exclusaoIndeterminada;
        boolean estadoValido = switch (estado) {
            case "CALCULADA" -> selecaoConcluida && !selecionadas.isEmpty();
            case "SEM_ITENS" -> selecaoConcluida && selecionadas.isEmpty();
            case "IMPEDIDA" -> selecaoConcluida && !impedimentos.isEmpty();
            case "INDETERMINADA" -> selecaoConcluida == !impedimentos.isEmpty();
            default -> false;
        };
        if (!recorteValido || !estadoValido || !selecionadas.containsAll(impedimentos)) {
            throw new Falha("RESPOSTA_MCP_INVALIDA");
        }
        if (dados.get("desconto") instanceof Map<?, ?> desconto) {
            if (!selecionadas.equals(iudsDaResposta(desconto.get("duplicatas"), iuds))
                    || !mesmoDecimal(desconto.get("taxaDescontoMensal"), argumentos.get("taxaDescontoMensal"))) {
                throw new Falha("RESPOSTA_MCP_INVALIDA");
            }
        }
        if (dados.get("custos") instanceof Map<?, ?> custos
                && (!Objects.equals(custos.get("enquadramentoIof"), argumentos.get("enquadramentoIof"))
                || !mesmoDecimal(custos.get("tarifa"), argumentos.get("tarifa"))
                || !custosCoerentes(custos))) {
            throw new Falha("RESPOSTA_MCP_INVALIDA");
        }
        return dados;
    }

    static Set<Object> iudsDaResposta(Object grupo, List<?> confirmados) {
        var verificados = new HashSet<>();
        if (grupo instanceof List<?> itens) {
            for (var item : itens) {
                var iud = ((Map<?, ?>) item).get("iud");
                if (!confirmados.contains(iud) || !verificados.add(iud)) {
                    throw new Falha("RESPOSTA_MCP_INVALIDA");
                }
            }
        }
        return verificados;
    }

    private static boolean custosCoerentes(Map<?, ?> custos) {
        var iof = (Map<?, ?>) custos.get("iof");
        var motivos = (List<?>) custos.get("motivosSemLiquido");
        boolean tarifaDesconhecida = !custos.containsKey("tarifa");
        boolean iofCalculado = "CALCULADO".equals(iof.get("estado"));
        boolean liquidoNaoPositivo = motivos.contains("VALOR_LIQUIDO_NAO_POSITIVO");
        var camposIof = iofCalculado
                ? Set.of("estado", "regraFiscal", "dataAntecipacao", "baseOperacao", "aliquotaDiaria",
                        "aliquotaAdicional", "valorDiario", "valorAdicional", "valorTotal")
                : Set.of("estado", "motivo");
        return iof.keySet().equals(camposIof)
                && tarifaDesconhecida == motivos.contains("TARIFA_DESCONHECIDA")
                && iofCalculado != motivos.contains("IOF_INDETERMINADO")
                && iofCalculado == custos.containsKey("valorAposIofAntesDeTarifa")
                && (!liquidoNaoPositivo || (iofCalculado && !tarifaDesconhecida))
                && (iofCalculado && !tarifaDesconhecida && !liquidoNaoPositivo)
                        == custos.containsKey("valorLiquidoEstimado");
    }

    static boolean mesmoDecimal(Object recebido, Object confirmado) {
        if (recebido == null || confirmado == null) {
            return recebido == confirmado;
        }
        try {
            return new BigDecimal((String) recebido).compareTo(new BigDecimal((String) confirmado)) == 0;
        } catch (NumberFormatException falha) {
            return false;
        }
    }

    private static Map<String, Object> objeto(String json) {
        try {
            var objeto = ClienteMcpFinanciamento.JSON.readValue(json, OBJETO);
            if (objeto != null) {
                return objeto;
            }
        } catch (IOException | IllegalArgumentException falha) {
            // Não reproduzir os argumentos recebidos.
        }
        throw new Falha("ARGUMENTOS_INVALIDOS");
    }

    private static String json(Object dados) {
        try {
            return McpJsonDefaults.getMapper().writeValueAsString(dados);
        } catch (IOException falha) {
            throw new Falha("SERIALIZACAO_INVALIDA");
        }
    }

    private static long exigirPrazoInterpretacao(long inicio, long agora) {
        long restante = LIMITE_DESCOBERTA_INTERPRETACAO.toNanos() - (agora - inicio);
        if (restante <= 0) {
            throw new Falha("TEMPO_MODELO_ESGOTADO");
        }
        return restante;
    }

    private Duration restante(long inicio, Duration limiteDaEtapa) {
        long restante = LIMITE_ATIVO.toNanos() - (nanoTempo.getAsLong() - inicio);
        if (restante <= 0) {
            throw new Falha("TEMPO_TOTAL_ESGOTADO");
        }
        return Duration.ofNanos(Math.min(restante, limiteDaEtapa.toNanos()));
    }

    private record Proposta(String ferramenta, Map<String, Object> argumentos) { }

    record Preparada(String ferramenta, Map<String, Object> argumentos, String apresentacao,
                     Map<String, ClienteMcpFinanciamento.ContratoSimulacao> contratos, boolean automatico,
                     long tempoAtivo, List<String> reaproveitadas) { }

    record Pedido(String texto, String premissasAnteriores) { }

    record Turno(String resposta, String premissas, boolean atualizarMemoria, Map<?, ?> dados) { }

    static final class Falha extends RuntimeException {
        private final String resultadoTelemetria;

        Falha(String codigo) {
            this(codigo, switch (codigo) {
                case "CANCELADA", "ENVIO_OPENAI_RECUSADO" -> "cancelada";
                case "TEMPO_MODELO_ESGOTADO", "TEMPO_MCP_ESGOTADO", "TEMPO_TOTAL_ESGOTADO" -> "timeout";
                case "PROPOSTA_INVALIDA", "ARGUMENTOS_INVALIDOS", "RECORTE_ALTERADO", "PEDIDO_INVALIDO",
                        "RETOMADA_INVALIDA", "CONTEXTO_EXCEDIDO" -> "rejeitada";
                default -> "falha";
            });
        }

        private Falha(String codigo, String resultadoTelemetria) {
            super(codigo);
            this.resultadoTelemetria = resultadoTelemetria;
        }

        boolean limparMemoria() {
            return switch (getMessage()) {
                case "PEDIDO_INVALIDO", "PROPOSTA_INVALIDA", "ARGUMENTOS_INVALIDOS", "CANCELADA",
                        "TEMPO_MODELO_ESGOTADO", "FALHA_MODELO", "FALHA_MODELO_RETOMADA",
                        "RETOMADA_SEM_CONTEXTO", "RETOMADA_INVALIDA", "RECORTE_ALTERADO", "CONTEXTO_EXCEDIDO",
                        "ESCLARECIMENTO_NECESSARIO" -> false;
                default -> true;
            };
        }
    }
}
