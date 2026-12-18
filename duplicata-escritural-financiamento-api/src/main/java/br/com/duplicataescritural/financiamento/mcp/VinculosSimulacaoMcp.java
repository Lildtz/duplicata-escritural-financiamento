package br.com.duplicataescritural.financiamento.mcp;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Recibo;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

final class VinculosSimulacaoMcp {
    static final String CHAMADOR = VinculosSimulacaoMcp.class.getName() + ".chamador";
    static final String FORMATO_REFERENCIA = "^[A-Za-z0-9_-]{1,64}$";
    private static final String FORMATO_CNPJ = "[A-Za-z0-9]{12}[0-9]{2}";

    private final Map<Chamador, Map<String, Agenda>> autorizacoes;

    VinculosSimulacaoMcp(Environment ambiente, String emissor) {
        var financiadores = Binder.get(ambiente)
                .bind("financiamento.mcp.financiadores", Bindable.listOf(Financiador.class)).orElse(List.of());
        var cnpjDaCredencial = ambiente.getProperty("financiamento.signataria.cnpj-financiador");
        if (!financiadores.isEmpty() && !corresponde(cnpjDaCredencial, FORMATO_CNPJ)) {
            throw new IllegalStateException("MCP exige o CNPJ completo do Financiador da credencial RDE");
        }

        var porChamador = new HashMap<Chamador, Map<String, Agenda>>();
        for (var financiador : financiadores) {
            if (financiador.sujeito() == null || financiador.sujeito().isBlank()
                    || !cnpjDaCredencial.equalsIgnoreCase(financiador.cnpjFinanciador())
                    || financiador.agendas() == null || financiador.agendas().isEmpty()) {
                throw new IllegalStateException("Vínculo MCP exige sujeito, Financiador da credencial RDE e Agendas");
            }
            var chamador = new Chamador(emissor, financiador.sujeito());
            if (porChamador.putIfAbsent(chamador, indexarAgendas(financiador.agendas())) != null) {
                throw new IllegalStateException("Vínculo MCP duplicado para o mesmo chamador");
            }
        }
        autorizacoes = Map.copyOf(porChamador);
    }

    Optional<Agenda> autorizar(Chamador chamador, String referencia) {
        return Optional.ofNullable(autorizacoes.getOrDefault(chamador, Map.of()).get(referencia));
    }

    private static Map<String, Agenda> indexarAgendas(List<Agenda> agendas) {
        var porReferencia = new HashMap<String, Agenda>();
        for (var agenda : agendas) {
            if (!corresponde(agenda.referencia(), FORMATO_REFERENCIA)
                    || !corresponde(agenda.cnpjSacador(), FORMATO_CNPJ)
                    || !corresponde(agenda.idProcessamento(), "[A-Za-z0-9_-]{20}")) {
                throw new IllegalStateException("Vínculo MCP exige referência, CNPJ completo do Sacador e recibo de Agenda válidos");
            }
            if (porReferencia.putIfAbsent(agenda.referencia(), agenda) != null) {
                throw new IllegalStateException("Referência de Agenda MCP duplicada para o mesmo chamador");
            }
        }
        return Map.copyOf(porReferencia);
    }

    private static boolean corresponde(String valor, String formato) {
        return valor != null && valor.matches(formato);
    }

    record Chamador(String emissor, String sujeito) { }

    record Financiador(String sujeito, String cnpjFinanciador, List<Agenda> agendas) { }

    record Agenda(String referencia, String cnpjSacador, String idProcessamento) {
        Recibo recibo() {
            return new Recibo(idProcessamento);
        }
    }
}
