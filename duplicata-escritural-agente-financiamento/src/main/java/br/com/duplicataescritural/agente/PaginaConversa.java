package br.com.duplicataescritural.agente;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import javax.net.ssl.SSLContext;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.util.WebUtils;

@Controller
@RequestMapping(AgenteWeb.RAIZ)
final class PaginaConversa {
    private static final String PAGINA = "conversa/jornada";
    private static final String ESTADO = PaginaConversa.class.getName();
    private final JornadaSimulacao jornada;
    private final URI recurso;
    private final String token;
    private final SSLContext tls;
    private final boolean simulado;

    PaginaConversa(JornadaSimulacao jornada, URI recurso, String token, SSLContext tls, boolean simulado) {
        this.jornada = jornada;
        this.recurso = recurso;
        this.token = token;
        this.tls = tls;
        this.simulado = simulado;
    }

    @ModelAttribute("simulado")
    boolean simulado() {
        return simulado;
    }

    @GetMapping("/entrar")
    String login() {
        return "conversa/entrar";
    }

    @GetMapping("/estilo.css")
    @ResponseBody
    ResponseEntity<ClassPathResource> estilo() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/css"))
                .body(new ClassPathResource("conversa/estilo.css"));
    }

    @GetMapping
    String conversa() {
        return PAGINA;
    }

    @PostMapping("/propor")
    String propor(HttpServletRequest req, HttpSession sessao, Model pagina, HttpServletResponse resp) {
        var pedido = campo(req, "pedido");
        if (pedido == null) {
            return aviso(pagina, resp, 400, "Pedido inválido", "Envie um único pedido de financiamento.");
        }
        var estado = estado(sessao);
        if (!estado.iniciarPedido()) {
            return ocupada(pagina, resp);
        }
        try (var mcp = new ClienteMcpFinanciamento().abrir(recurso, token, tls)) {
            var preparada = jornada.prepararWeb(pedido, mcp, token);
            pagina.addAttribute("operacao", ClienteMcpFinanciamento.PLANEJAR.equals(preparada.ferramenta())
                    ? "Planejar financiamento" : "Simular desconto");
            pagina.addAttribute("premissas", premissas(preparada.argumentos()));
            pagina.addAttribute("pedido", pedido);
            pagina.addAttribute("referencia", estado.publicar(preparada));
            return PAGINA;
        } catch (RuntimeException falha) {
            return falha(pagina, resp, falha);
        } finally {
            estado.liberar();
        }
    }

    @PostMapping("/confirmar")
    String confirmar(HttpServletRequest req, HttpSession sessao, Model pagina, HttpServletResponse resp) {
        var estado = estado(sessao);
        var preparada = estado.consumir(campo(req, "referencia"), true);
        if (preparada == null) {
            return indisponivel(pagina, resp);
        }
        try (var mcp = new ClienteMcpFinanciamento().abrir(recurso, token, tls)) {
            var dados = jornada.executarWeb(preparada, mcp).dados();
            var linhas = ResumoFinanceiro.formatar(dados).lines().toList();
            pagina.addAttribute("tituloResultado", linhas.getFirst());
            pagina.addAttribute("resultado", linhas.subList(1, linhas.size()));
            pagina.addAttribute("bloqueado", "FALHA".equals(dados.get("estado")));
            var composicao = dados.get("diagnostico") instanceof Map<?, ?> diagnostico
                    ? diagnostico.get("melhorComposicao") : dados.get("composicao");
            if (composicao instanceof Map<?, ?> selecao && selecao.get("duplicatas") instanceof List<?> itens) {
                pagina.addAttribute("composicao", itens.stream().map(item -> ((Map<?, ?>) item).get("iud")).toList());
            }
            return PAGINA;
        } catch (RuntimeException falha) {
            return falha(pagina, resp, falha);
        } finally {
            estado.liberar();
        }
    }

    @PostMapping("/cancelar")
    String cancelar(HttpServletRequest req, HttpSession sessao, Model pagina, HttpServletResponse resp) {
        if (estado(sessao).consumir(campo(req, "referencia"), false) == null) {
            return indisponivel(pagina, resp);
        }
        jornada.cancelarWeb();
        return aviso(pagina, resp, 200, "Consulta cancelada", "Você pode iniciar outro pedido.");
    }

    private static String campo(HttpServletRequest req, String nome) {
        var valores = req.getParameterValues(nome);
        return req.getParameterMap().keySet().equals(Set.of(nome, "_csrf")) && valores != null && valores.length == 1
                && req.getParameterValues("_csrf").length == 1 ? valores[0] : null;
    }

    private static Estado estado(HttpSession sessao) {
        synchronized (WebUtils.getSessionMutex(sessao)) {
            if (sessao.getAttribute(ESTADO) instanceof Estado existente) {
                return existente;
            }
            var novo = new Estado(System::nanoTime);
            sessao.setAttribute(ESTADO, novo);
            return novo;
        }
    }

    private static List<Premissa> premissas(Map<String, Object> argumentos) {
        var taxa = new BigDecimal((String) argumentos.get("taxaDescontoMensal")).movePointRight(2);
        var regime = switch ((String) argumentos.get("enquadramentoIof")) {
            case "REGIME_GERAL_PJ" -> "Regime geral PJ";
            case "SIMPLES_NACIONAL_COMPROVADO" -> "Simples Nacional comprovado";
            case "DESCONHECIDO_ENTRE_REGIMES_SUPORTADOS" -> "Desconhecido entre os regimes suportados";
            case "FORA_DO_RECORTE" -> "Fora do recorte da simulação";
            default -> "Desconhecido";
        };
        return Arrays.asList(
                new Premissa("Agenda", List.of((String) argumentos.get("referenciaAgenda"))),
                new Premissa("Duplicatas (IUDs)", ((List<?>) argumentos.get("iuds")).stream().map(Object::toString).toList()),
                new Premissa("Taxa mensal", List.of(ResumoFinanceiro.numero(taxa.toPlainString(), 0) + "%")),
                new Premissa("Regime de IOF", List.of(regime)),
                new Premissa("Tarifa", List.of(argumentos.get("tarifa") == null ? "Desconhecida"
                        : ResumoFinanceiro.reais(argumentos.get("tarifa")))),
                argumentos.get("valorAlvoLiquido") == null ? null
                        : new Premissa("Meta de líquido", List.of(ResumoFinanceiro.reais(argumentos.get("valorAlvoLiquido")))),
                argumentos.get("concentracaoNominalMaximaPorSacado") instanceof String teto
                        ? new Premissa("Teto por Sacado", List.of(ResumoFinanceiro.numero(teto, 0) + "% do nominal")) : null,
                argumentos.get("prazoMaximoDiasCorridos") instanceof Number prazo
                        ? new Premissa("Prazo máximo por Duplicata", List.of(prazo + " dias corridos")) : null)
                .stream().filter(java.util.Objects::nonNull).toList();
    }

    private static String falha(Model pagina, HttpServletResponse resp, RuntimeException falha) {
        if (falha instanceof ClienteMcpFinanciamento.ContratoIncompativel) {
            return aviso(pagina, resp, 502, "Consulta indisponível",
                    "A operação disponível mudou ou o contrato é incompatível. Inicie outro pedido.");
        }
        if (falha instanceof JornadaSimulacao.Falha erro) {
            return switch (erro.getMessage()) {
                case "ESCLARECIMENTO_NECESSARIO" -> aviso(pagina, resp, 422, "Preciso de mais informações",
                        "Indique se quer estimar o líquido ou atingir uma meta. Confira Agenda, IUDs, taxa mensal, IOF e tarifa.");
                case "PROPOSTA_INVALIDA", "ARGUMENTOS_INVALIDOS", "PEDIDO_INVALIDO", "CONTEXTO_EXCEDIDO", "CREDENCIAL_NO_PEDIDO" ->
                        aviso(pagina, resp, 422, "Pedido não aceito", "Revise as condições e envie um pedido com dados fictícios.");
                case "TEMPO_MODELO_ESGOTADO", "TEMPO_MCP_ESGOTADO", "TEMPO_TOTAL_ESGOTADO" ->
                        aviso(pagina, resp, 504, "Tempo de consulta esgotado", "Inicie outro pedido para fazer uma nova consulta.");
                default -> aviso(pagina, resp, 502, "Consulta indisponível", "Inicie outro pedido para fazer uma nova consulta.");
            };
        }
        return aviso(pagina, resp, 502, "Consulta indisponível", "Inicie outro pedido para fazer uma nova consulta.");
    }

    private static String ocupada(Model pagina, HttpServletResponse resp) {
        return aviso(pagina, resp, 409, "Consulta em andamento", "Aguarde o resultado na aba onde iniciou o pedido.");
    }

    private static String indisponivel(Model pagina, HttpServletResponse resp) {
        return aviso(pagina, resp, 409, "Proposta indisponível", "Inicie outro pedido para revisar novas premissas.");
    }

    private static String aviso(Model pagina, HttpServletResponse resp, int status, String titulo, String mensagem) {
        resp.setStatus(status);
        pagina.addAttribute("tituloAviso", titulo);
        pagina.addAttribute("aviso", mensagem);
        pagina.addAttribute("bloqueado", status >= 400);
        return PAGINA;
    }

    record Premissa(String rotulo, List<String> valores) { }

    static final class Estado {
        private static final long VIGENCIA = Duration.ofMinutes(5).toNanos();
        private final LongSupplier nanoTempo;
        private Pendente pendente;
        private boolean ocupada;

        Estado(LongSupplier nanoTempo) {
            this.nanoTempo = nanoTempo;
        }

        synchronized boolean iniciarPedido() {
            if (ocupada) {
                return false;
            }
            pendente = null;
            ocupada = true;
            return true;
        }

        synchronized String publicar(JornadaSimulacao.Preparada proposta) {
            var referencia = UUID.randomUUID().toString();
            pendente = new Pendente(referencia, proposta, nanoTempo.getAsLong());
            return referencia;
        }

        synchronized JornadaSimulacao.Preparada consumir(String referencia, boolean executar) {
            if (pendente != null && nanoTempo.getAsLong() - pendente.criada() >= VIGENCIA) {
                pendente = null;
            }
            if (ocupada || pendente == null || !pendente.referencia().equals(referencia)) {
                return null;
            }
            var proposta = pendente.proposta();
            pendente = null;
            ocupada = executar;
            return proposta;
        }

        synchronized void liberar() {
            ocupada = false;
        }

        private record Pendente(String referencia, JornadaSimulacao.Preparada proposta, long criada) { }
    }
}
