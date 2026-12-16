package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.DadosEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.FotografiaSacador;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class InsercaoIdempotenteProcessamento {

    private final ProcessamentoEscrituracaoRepository processamentos;
    private final JsonMapper json;

    public InsercaoIdempotenteProcessamento(ProcessamentoEscrituracaoRepository processamentos, JsonMapper json) {
        this.processamentos = processamentos;
        this.json = json;
    }

    public Optional<UUID> inserirSeAusente(FotografiaSacador sacador, String chave, DadosEscrituracao dados, Instant recebidoEm) {
        var id = UUID.randomUUID();
        int inseridos = processamentos.inserirSeAusente(id, sacador.id(), chave, json.writeValueAsString(dados),
                json.writeValueAsString(sacador), recebidoEm.atOffset(ZoneOffset.UTC));
        return switch (inseridos) {
            case 0 -> Optional.empty();
            case 1 -> Optional.of(id);
            default -> throw new IllegalStateException("Quantidade inesperada de linhas na admissão da Escrituração");
        };
    }
}
