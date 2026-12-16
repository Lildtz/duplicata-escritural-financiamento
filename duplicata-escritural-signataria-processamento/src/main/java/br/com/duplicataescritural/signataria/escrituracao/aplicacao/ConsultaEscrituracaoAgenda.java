package br.com.duplicataescritural.signataria.escrituracao.aplicacao;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConsultaEscrituracaoAgenda {
    public static final String ORIGEM_ESCRITURACAO = "SIGNATARIA_LOCAL";

    private final JdbcClient jdbc;

    public ConsultaEscrituracaoAgenda(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, timeout = 10)
    public List<FatosDuplicata> consultar(UUID sacadorId, Cnpj sacadorCnpj, Instant referenciaEm) {
        return jdbc.sql("""
                SELECT id, iud, sacador_id, sacador_cnpj, dados -> 'sacado' ->> 'cnpj' AS sacado_cnpj,
                       (dados ->> 'dataFaturamento')::date AS faturamento,
                       (dados ->> 'dataVencimento')::date AS vencimento,
                       (dados ->> 'valorDuplicata')::numeric AS valor_face, escriturada_em
                FROM escrituradora.duplicata
                WHERE sacador_id = :sacador AND sacador_cnpj = :cnpj AND escriturada_em <= :referencia
                ORDER BY escriturada_em, id
                """).param("sacador", sacadorId).param("cnpj", sacadorCnpj.valor())
                .param("referencia", referenciaEm.atOffset(ZoneOffset.UTC))
                .query((linha, numero) -> new FatosDuplicata(linha.getObject("id", UUID.class), linha.getString("iud"),
                        linha.getObject("sacador_id", UUID.class), new Cnpj(linha.getString("sacador_cnpj")),
                        new Cnpj(linha.getString("sacado_cnpj")), linha.getObject("faturamento", LocalDate.class),
                        linha.getObject("vencimento", LocalDate.class), linha.getBigDecimal("valor_face"),
                        linha.getObject("escriturada_em", OffsetDateTime.class).toInstant()))
                .list();
    }

    public record FatosDuplicata(UUID duplicataId, String iud, UUID sacadorId, Cnpj sacadorCnpj, Cnpj sacadoCnpj,
            LocalDate faturamento, LocalDate vencimento, BigDecimal valorFace, Instant escrituradaEm) { }
}
