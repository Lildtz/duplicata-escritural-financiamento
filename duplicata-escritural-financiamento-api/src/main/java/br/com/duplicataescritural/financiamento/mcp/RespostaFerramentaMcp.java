package br.com.duplicataescritural.financiamento.mcp;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;

final class RespostaFerramentaMcp {
    private RespostaFerramentaMcp() { }

    static CallToolResult falhaBusca(EstadoBusca estado) {
        return switch (estado) {
            case NAO_ENCONTRADO -> agendaInacessivel();
            case NAO_DISPONIVEL -> erro("NAO_DISPONIVEL", "A fotografia da Agenda ainda não está disponível.");
            case LIMITE_ATINGIDO -> erro("LIMITE_ATINGIDO", "O orçamento da consulta RDE foi atingido.");
            case ENCONTRADO -> throw new IllegalArgumentException("A busca encontrou a fotografia");
        };
    }

    static CallToolResult falhaRegistradora(FalhaRegistradora falha) {
        return switch (falha.motivo()) {
            case RECURSO_NAO_ENCONTRADO, ACESSO_NEGADO -> agendaInacessivel();
            default -> erro(falha.motivo().name(), "A consulta RDE falhou.");
        };
    }

    static CallToolResult agendaInacessivel() {
        return erro("AGENDA_INACESSIVEL", "Agenda indisponível para esta solicitação.");
    }

    static CallToolResult erro(String codigo, String mensagem) {
        return resposta(Map.of("estado", "FALHA", "codigo", codigo, "mensagem", mensagem), true);
    }

    static CallToolResult resposta(Map<String, Object> resultado, boolean erro) {
        try {
            var texto = TextContent.builder(McpJsonDefaults.getMapper().writeValueAsString(resultado)).build();
            return CallToolResult.builder(List.of(texto)).isError(erro).structuredContent(resultado).build();
        } catch (IOException falha) {
            throw new IllegalStateException("Falha ao serializar resultado MCP", falha);
        }
    }
}
