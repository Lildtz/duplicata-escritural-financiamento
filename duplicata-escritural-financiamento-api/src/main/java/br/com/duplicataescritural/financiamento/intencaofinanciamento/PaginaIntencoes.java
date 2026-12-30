package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.math.BigDecimal;
import java.security.Principal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.intencaofinanciamento.ServicoRegistroIntencao.Bloqueio;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

@Controller
@Profile("local")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "financiamento.intencao", name = {"habilitada", "interface-habilitada"}, havingValue = "true")
@RequestMapping(SegurancaIntencoes.RAIZ)
class PaginaIntencoes {
    private static final String PREPARAR = "intencoes/preparar";
    private static final String RESULTADO = "intencoes/resultado";
    private final ServicoRegistroIntencao servico;
    private final SegurancaIntencoes seguranca;

    PaginaIntencoes(ServicoRegistroIntencao servico, SegurancaIntencoes seguranca) {
        this.servico = servico;
        this.seguranca = seguranca;
    }

    @GetMapping("/entrar")
    String entrar() {
        return "intencoes/entrar";
    }

    @ModelAttribute("formato")
    Formato formato() {
        return new Formato();
    }

    @GetMapping
    String preparar(Principal principal, Model modelo) {
        modelo.addAttribute("agendas", servico.agendasDoOperador(seguranca.operador(principal.getName())));
        return PREPARAR;
    }

    @PostMapping("/preparar")
    String preparar(@RequestParam MultiValueMap<String, String> campos, Principal principal, Model modelo,
            HttpServletResponse resposta) {
        FormularioIntencao.Preparacao entrada;
        try {
            entrada = FormularioIntencao.preparar(campos);
        } catch (IllegalArgumentException invalida) {
            resposta.setStatus(400);
            modelo.addAttribute("erro", invalida.getMessage());
            modelo.addAttribute("preenchido", campos.toSingleValueMap());
            return preparar(principal, modelo);
        }
        try {
            var revisao = servico.preparar(seguranca.operador(principal.getName()), entrada.agenda(), entrada.iuds(), entrada.pedido());
            modelo.addAttribute("agenda", entrada.agenda());
            modelo.addAttribute("revisao", revisao);
            return "intencoes/revisar";
        } catch (Bloqueio bloqueio) {
            var erro = switch (bloqueio.motivo()) {
                case INSUFICIENTE_NO_RECORTE -> "A meta não foi atingida. Revise os IUDs e as condições da simulação.";
                case INDETERMINADO -> "O resultado financeiro é indeterminado para as Duplicatas informadas.";
                default -> throw bloqueio;
            };
            resposta.setStatus(422);
            modelo.addAttribute("erro", erro);
            modelo.addAttribute("preenchido", campos.toSingleValueMap());
            return preparar(principal, modelo);
        }
    }

    @PostMapping("/confirmar")
    String confirmar(@RequestParam MultiValueMap<String, String> campos, Principal principal, Model modelo,
            HttpServletResponse resposta) {
        FormularioIntencao.Acao acao;
        try {
            acao = FormularioIntencao.acao(campos);
        } catch (IllegalArgumentException invalida) {
            return entradaInvalida(modelo, resposta);
        }
        var confirmacao = servico.confirmar(seguranca.operador(principal.getName()), acao.agenda(), acao.revisao());
        modelo.addAttribute("titulo", confirmacao.jaRegistrada() ? "Interesse no financiamento já registrado" : "Interesse no financiamento registrado");
        modelo.addAttribute("protocolo", confirmacao.protocolo());
        return RESULTADO;
    }

    @PostMapping("/cancelar")
    String cancelar(@RequestParam MultiValueMap<String, String> campos, Principal principal, Model modelo,
            HttpServletResponse resposta) {
        FormularioIntencao.Acao acao;
        try {
            acao = FormularioIntencao.acao(campos);
        } catch (IllegalArgumentException invalida) {
            return entradaInvalida(modelo, resposta);
        }
        servico.cancelar(seguranca.operador(principal.getName()), acao.agenda(), acao.revisao());
        modelo.addAttribute("titulo", "Revisão cancelada");
        modelo.addAttribute("mensagem", "Você pode preparar uma nova composição quando precisar.");
        return RESULTADO;
    }

    @GetMapping("/recuperar")
    String recuperar(Principal principal, Model modelo) {
        modelo.addAttribute("agendas", servico.agendasDoOperador(seguranca.operador(principal.getName())));
        return "intencoes/recuperar";
    }

    @PostMapping("/recuperar")
    String recuperar(@RequestParam MultiValueMap<String, String> campos, Principal principal, Model modelo,
            HttpServletResponse resposta) {
        FormularioIntencao.Acao acao;
        try {
            acao = FormularioIntencao.acao(campos);
        } catch (IllegalArgumentException invalida) {
            return entradaInvalida(modelo, resposta);
        }
        try {
            var protocolo = servico.recuperar(seguranca.operador(principal.getName()), acao.agenda(), acao.revisao());
            if (protocolo.isPresent()) {
                modelo.addAttribute("titulo", "Protocolo recuperado");
                modelo.addAttribute("protocolo", protocolo.get());
                return RESULTADO;
            }
        } catch (Bloqueio bloqueio) {
            if (bloqueio.motivo() != ServicoRegistroIntencao.Motivo.RECURSO_INACESSIVEL) {
                throw bloqueio;
            }
        }
        resposta.setStatus(404);
        modelo.addAttribute("titulo", "Protocolo indisponível");
        modelo.addAttribute("mensagem", "Confira a Agenda e a referência da revisão.");
        return RESULTADO;
    }

    private static String entradaInvalida(Model modelo, HttpServletResponse resposta) {
        resposta.setStatus(400);
        modelo.addAttribute("titulo", "Solicitação inválida");
        modelo.addAttribute("mensagem", "Prepare uma nova composição para continuar.");
        return RESULTADO;
    }

    @ExceptionHandler(Bloqueio.class)
    ModelAndView mensagem(Bloqueio falha, HttpServletResponse resposta) {
        var titulo = switch (falha.motivo()) {
            case RECURSO_INACESSIVEL -> "Agenda indisponível para esta solicitação";
            case INSUFICIENTE_NO_RECORTE -> "A meta não foi atingida";
            case INDETERMINADO -> "Resultado financeiro indeterminado";
            case EXPIRADA -> "Prazo de revisão encerrado";
            case CANCELADA -> "Revisão cancelada";
            case JA_REGISTRADA -> "Interesse no financiamento já registrado";
            case REVISAO_DIVERGENTE -> "A composição precisa de uma nova revisão";
            case CONSULTA_INDISPONIVEL, PRAZO_CONFIRMACAO_EXCEDIDO -> "Consulta temporariamente indisponível";
        };
        var status = switch (falha.motivo()) {
            case RECURSO_INACESSIVEL -> 404;
            case INSUFICIENTE_NO_RECORTE, INDETERMINADO -> 422;
            case CONSULTA_INDISPONIVEL, PRAZO_CONFIRMACAO_EXCEDIDO -> 503;
            default -> 409;
        };
        resposta.setStatus(status);
        var orientacao = falha.motivo() == ServicoRegistroIntencao.Motivo.RECURSO_INACESSIVEL
                ? "Para continuar, solicite uma nova análise pelo canal autorizado."
                : "Confira as premissas e prepare uma nova composição para continuar.";
        return new ModelAndView(RESULTADO, Map.of("titulo", titulo, "mensagem", orientacao));
    }

    @ExceptionHandler(FalhaRegistradora.class)
    ModelAndView consultaIndisponivel(HttpServletResponse resposta) {
        resposta.setStatus(503);
        return new ModelAndView(RESULTADO, Map.of("titulo", "Consulta temporariamente indisponível",
                "mensagem", "Tente novamente quando a Agenda estiver disponível."));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ModelAndView resultadoIndisponivel(HttpServletResponse resposta) {
        resposta.setStatus(503);
        return new ModelAndView(RESULTADO, Map.of("titulo", "Resultado temporariamente indisponível",
                "mensagem", "Se você já enviou uma confirmação, volte à preparação e use Recuperar protocolo."));
    }

    public static final class Formato {
        private static final Locale BRASIL = Locale.forLanguageTag("pt-BR");
        private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm:ss", BRASIL)
                .withZone(ZoneId.of("America/Sao_Paulo"));

        public String brl(String valor) {
            return NumberFormat.getCurrencyInstance(BRASIL).format(new BigDecimal(valor));
        }

        public String percentual(String valor) {
            return valor.replace('.', ',') + "%";
        }

        public String taxaMensal(String fracao) {
            return percentual(new BigDecimal(fracao).movePointRight(2).stripTrailingZeros().toPlainString());
        }

        public String hora(Instant instante) {
            return HORA.format(instante);
        }
    }
}
