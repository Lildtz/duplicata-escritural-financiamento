package br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Estado;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Referencias;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RepositorioAgenda {
    private final JdbcClient jdbc;

    public RepositorioAgenda(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public ProcessamentoAgenda incluir(UUID id, UUID optInId, Financiador financiador, Sacador sacador,
            ParametrosAgenda parametros, Instant recebidoEm) {
        return jdbc.sql("""
                INSERT INTO escrituradora.processamento_agenda (id, opt_in_id, financiador_id, financiador_cnpj,
                    sacador_id, sacador_cnpj, nome, abrangencia, termos_aceitos, vencimento_de, vencimento_ate,
                    valor_face_de, valor_face_ate, recebido_em, proxima_tentativa_em)
                VALUES (:id, :optIn, :financiador, :financiadorCnpj, :sacador, :sacadorCnpj, :nome, :abrangencia,
                    :termos, :vencimentoDe, :vencimentoAte, :valorDe, :valorAte, :recebido, :recebido)
                RETURNING *
                """).param("id", id).param("optIn", optInId)
                .param("financiador", financiador.id()).param("financiadorCnpj", financiador.documento().valor())
                .param("sacador", sacador.id()).param("sacadorCnpj", sacador.cnpj().valor())
                .param("nome", parametros.nome()).param("abrangencia", parametros.abrangencia().name())
                .param("termos", parametros.termosAceitos())
                .param("vencimentoDe", parametros.vencimentoDe()).param("vencimentoAte", parametros.vencimentoAte())
                .param("valorDe", parametros.valorFaceDe()).param("valorAte", parametros.valorFaceAte())
                .param("recebido", recebidoEm.atOffset(ZoneOffset.UTC))
                .query(RepositorioAgenda::ler).single();
    }

    public Optional<ProcessamentoAgenda> buscarDoFinanciador(Financiador financiador, String referencia) {
        return jdbc.sql("""
                SELECT * FROM escrituradora.processamento_agenda
                WHERE referencia_processamento = :referencia AND financiador_id = :id AND financiador_cnpj = :cnpj
                """).param("referencia", referencia)
                .param("id", financiador.id()).param("cnpj", financiador.documento().valor())
                .query(RepositorioAgenda::ler).optional();
    }

    private static ProcessamentoAgenda ler(ResultSet linha, int numero) throws SQLException {
        var financiador = new Financiador(linha.getObject("financiador_id", UUID.class), new Cnpj(linha.getString("financiador_cnpj")));
        var sacador = new Sacador(linha.getObject("sacador_id", UUID.class), new Cnpj(linha.getString("sacador_cnpj")));
        var parametros = new ParametrosAgenda(sacador.cnpj(), linha.getString("nome"),
                Abrangencia.valueOf(linha.getString("abrangencia")), linha.getBoolean("termos_aceitos"),
                linha.getObject("vencimento_de", LocalDate.class), linha.getObject("vencimento_ate", LocalDate.class),
                linha.getBigDecimal("valor_face_de"), linha.getBigDecimal("valor_face_ate"));
        var referencias = new Referencias(linha.getString("referencia_processamento"), linha.getString("referencia_agenda"),
                linha.getString("referencia_carteira"));
        return new ProcessamentoAgenda(linha.getObject("id", UUID.class), referencias, linha.getObject("opt_in_id", UUID.class),
                financiador, sacador, parametros, instante(linha, "recebido_em"), Estado.valueOf(linha.getString("estado")),
                linha.getInt("tentativas"), instante(linha, "proxima_tentativa_em"), linha.getObject("reserva_token", UUID.class),
                instante(linha, "reservado_em"), instante(linha, "reserva_expira_em"), instante(linha, "tentativa_iniciada_em"),
                instante(linha, "referencia_recebiveis_em"), instante(linha, "materializada_em"),
                instante(linha, "autorizacao_decidida_em"), instante(linha, "finalizado_em"), linha.getString("diagnostico"));
    }

    private static Instant instante(ResultSet linha, String coluna) throws SQLException {
        var valor = linha.getObject(coluna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }
}
