package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Pedido;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import org.springframework.util.MultiValueMap;

final class FormularioIntencao {
    private static final Pattern DECIMAL = Pattern.compile("[0-9]+([.,][0-9]+)?");
    private static final Pattern BRL = Pattern.compile("[0-9]+([.,][0-9]{1,2}0*)?");
    private static final Pattern IUD = Pattern.compile("[0-9]{20}");
    private static final Set<String> PREPARACAO = Set.of("agenda", "iuds", "meta", "taxa", "regime", "tarifa",
            "concentracao", "prazo", "_csrf");
    private static final Set<String> ACAO = Set.of("agenda", "revisao", "_csrf");

    private FormularioIntencao() { }

    static Preparacao preparar(MultiValueMap<String, String> campos) {
        validarCampos(campos, PREPARACAO);
        var agenda = agenda(campos);
        var iuds = List.of(obrigatorio(campos, "iuds").split("\\s+", 11));
        if (iuds.size() > 10 || iuds.stream().anyMatch(iud -> !IUD.matcher(iud).matches())
                || new HashSet<>(iuds).size() != iuds.size()) {
            throw new IllegalArgumentException("Informe de 1 a 10 IUDs distintos de 20 dígitos.");
        }
        var concentracao = opcional(campos, "concentracao").map(valor -> numero(valor, DECIMAL, "Concentração"));
        var prazo = opcional(campos, "prazo").map(FormularioIntencao::prazo);
        var regime = switch (obrigatorio(campos, "regime")) {
            case "REGIME_GERAL_PJ" -> EnquadramentoIof.REGIME_GERAL_PJ;
            case "SIMPLES_NACIONAL_COMPROVADO" -> EnquadramentoIof.SIMPLES_NACIONAL_COMPROVADO;
            default -> throw new IllegalArgumentException("Selecione um regime de IOF válido.");
        };
        var pedido = new Pedido(numero(obrigatorio(campos, "meta"), BRL, "Meta de líquido"),
                numero(obrigatorio(campos, "taxa"), DECIMAL, "Taxa mensal").movePointLeft(2),
                new PremissasCustos(regime, Optional.of(numero(obrigatorio(campos, "tarifa"), BRL, "Tarifa"))),
                concentracao, prazo.isPresent() ? OptionalInt.of(prazo.get()) : OptionalInt.empty());
        return new Preparacao(agenda, iuds, pedido);
    }

    static Acao acao(MultiValueMap<String, String> campos) {
        validarCampos(campos, ACAO);
        var id = obrigatorio(campos, "revisao");
        var uuid = UUID.fromString(id);
        if (!uuid.toString().equals(id)) {
            throw new IllegalArgumentException("Revisão inválida.");
        }
        return new Acao(agenda(campos), uuid);
    }

    private static void validarCampos(MultiValueMap<String, String> campos, Set<String> aceitos) {
        if (!aceitos.containsAll(campos.keySet()) || campos.values().stream().anyMatch(valores -> valores.size() != 1)) {
            throw new IllegalArgumentException("A solicitação contém campos inválidos ou repetidos.");
        }
    }

    private static String agenda(MultiValueMap<String, String> campos) {
        var referencia = obrigatorio(campos, "agenda");
        if (!VinculoIntencao.referenciaValida(referencia)) {
            throw new IllegalArgumentException("Selecione uma Agenda válida.");
        }
        return referencia;
    }

    private static String obrigatorio(MultiValueMap<String, String> campos, String campo) {
        return opcional(campos, campo).orElseThrow(() -> new IllegalArgumentException("Preencha os campos obrigatórios."));
    }

    private static Optional<String> opcional(MultiValueMap<String, String> campos, String campo) {
        return Optional.ofNullable(campos.getFirst(campo)).map(String::strip).filter(valor -> !valor.isEmpty());
    }

    private static BigDecimal numero(String valor, Pattern formato, String rotulo) {
        if (!formato.matcher(valor).matches()) {
            throw new IllegalArgumentException(rotulo + " deve ser um número não negativo no formato indicado.");
        }
        return new BigDecimal(valor.replace(',', '.'));
    }

    private static int prazo(String valor) {
        if (!valor.matches("[0-9]+")) {
            throw new IllegalArgumentException("O vencimento máximo deve ser informado em dias inteiros.");
        }
        try {
            return Integer.parseInt(valor);
        } catch (NumberFormatException limite) {
            throw new IllegalArgumentException("O vencimento máximo excede o limite de dias.");
        }
    }

    record Preparacao(String agenda, List<String> iuds, Pedido pedido) { }
    record Acao(String agenda, UUID revisao) { }
}
