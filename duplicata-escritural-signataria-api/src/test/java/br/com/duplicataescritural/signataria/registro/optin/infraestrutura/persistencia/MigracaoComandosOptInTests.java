package br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class MigracaoComandosOptInTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @Test
    void aplicaV6SobreV5PreservandoLinhasEChecksums() {
        var fonte = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var configuracao = Flyway.configure().dataSource(fonte).schemas("escrituradora");
        var v5 = configuracao.target("5").load();
        assertThat(v5.migrate().migrationsExecuted).isEqualTo(5);
        var checksums = checksums(v5);
        assertThat(checksums).hasSize(5);

        var jdbc = JdbcClient.create(fonte);
        var sacador = UUID.randomUUID();
        var financiador = UUID.randomUUID();
        var optIn = UUID.randomUUID();
        var cnpj = new Cnpj("12ABC34501DE35");
        var informado = Instant.parse("2026-11-12T09:00:00.123456Z").toString();
        jdbc.sql("""
                INSERT INTO escrituradora.sacador (id, cnpj, nome, domicilio, inicio_operacao, habilitado)
                VALUES (:sacador, :cnpj, 'Sacador fictício', '{}', DATE '2025-01-01', true)
                """).param("sacador", sacador).param("cnpj", cnpj.valor()).update();
        jdbc.sql("""
                INSERT INTO escrituradora.autorizacao_consulta
                    (id, financiador_id, sacador_id, cnpj_sacador, operacao, chave_idempotencia, solicitada_em, fim_vigencia, estado)
                VALUES (gen_random_uuid(), :financiador, :sacador, :cnpj, 'SOLICITAR_AUTORIZACAO_CONSULTA',
                    'legado', CAST(:quando AS timestamptz), CAST(:quando AS timestamptz) + INTERVAL '2 days', 'PENDENTE')
                """).param("financiador", financiador).param("sacador", sacador).param("cnpj", cnpj.valor())
                .param("quando", informado).update();
        jdbc.sql("""
                INSERT INTO escrituradora.opt_in_rde (
                    id, versao, identificador_externo, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    codigo_autorizacao, data_autorizacao, abrangencia, inicio_vigencia, fim_vigencia,
                    informado_em, limite_manifestacao, anuencia_financiador_id, anuencia_financiador_cnpj,
                    anuencia_sacador_id, anuencia_sacador_cnpj, anuencia_codigo_autorizacao, anuencia_data_autorizacao,
                    anuencia_abrangencia, anuencia_inicio_vigencia, anuencia_fim_vigencia, resultado_manifestacao,
                    manifestada_em, manifestacao_efetivada_em, autor_cancelamento, cancelamento_efetivado_em)
                SELECT :id, 2, 'referencia-opaca', :financiador, '11222333000181', :sacador, :cnpj,
                    'anuencia', DATE '2026-11-11', 'AGENDA_ATIVA', t, t + INTERVAL '2 days', t, t + INTERVAL '1 day',
                    :financiador, '11222333000181', :sacador, :cnpj, 'anuencia', DATE '2026-11-11',
                    'AGENDA_ATIVA', t, t + INTERVAL '2 days', 'APROVADO', t, t, 'SACADOR', t + INTERVAL '1 second'
                FROM (SELECT CAST(:quando AS timestamptz) AS t) horario
                """).param("id", optIn).param("financiador", financiador).param("sacador", sacador)
                .param("cnpj", cnpj.valor()).param("quando", informado).update();
        assertThat(jdbc.sql("""
                INSERT INTO escrituradora.processamento_opt_in (
                    id, tipo, opt_in_previsto_id, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    codigo_autorizacao, data_autorizacao, abrangencia, inicio_vigencia, fim_vigencia, recebido_em,
                    estado, tentativas, reservado_em, reserva_expira_em, proxima_tentativa_em, concluido_em,
                    opt_in_criado_id, diagnostico)
                SELECT gen_random_uuid(), 'INFORME_OPT_IN', CASE WHEN n = 3 THEN :alvo ELSE gen_random_uuid() END,
                    :financiador, '11222333000181', :sacador, :cnpj, 'anuencia', :data, 'AGENDA_ATIVA',
                    t, t + INTERVAL '2 days', t,
                    (ARRAY['PENDENTE', 'EM_EXECUCAO', 'CONCLUIDO', 'PENDENTE', 'REJEITADO', 'FALHA_DEFINITIVA'])[n],
                    CASE WHEN n = 1 THEN 0 ELSE 1 END, CASE WHEN n <> 1 THEN t END,
                    CASE WHEN n = 2 THEN t + INTERVAL '1 minute' END,
                    CASE WHEN n IN (1, 4) THEN t + INTERVAL '5 seconds' END,
                    CASE WHEN n IN (3, 5, 6) THEN t END, CASE WHEN n = 3 THEN :alvo END,
                    (ARRAY[NULL, NULL, NULL, 'RESERVA_EXPIRADA', 'ANUENCIA_AUSENTE', 'ERRO_TECNICO'])[n]
                FROM generate_series(1, 6) AS n CROSS JOIN (SELECT CAST(:quando AS timestamptz) AS t) horario
                """).param("alvo", optIn).param("financiador", financiador).param("sacador", sacador)
                .param("cnpj", cnpj.valor()).param("data", LocalDate.of(2026, 11, 11)).param("quando", informado).update()).isEqualTo(6);

        var informes = jdbc.sql("SELECT to_jsonb(p)::text FROM escrituradora.processamento_opt_in p ORDER BY id")
                .query(String.class).list();
        var agregado = jdbc.sql("SELECT to_jsonb(o)::text FROM escrituradora.opt_in_rde o").query(String.class).single();
        var autorizacao = jdbc.sql("SELECT to_jsonb(a)::text FROM escrituradora.autorizacao_consulta a").query(String.class).single();

        var v6 = configuracao.target("6").load();
        assertThat(v6.migrate().migrationsExecuted).isEqualTo(1);
        v6.validate();
        assertThat(checksums(v6)).startsWith(checksums).hasSize(6);
        assertThat(jdbc.sql("""
                SELECT (to_jsonb(p) - ARRAY[
                    'opt_in_alvo_id', 'motivo_recusa', 'efetivado_em', 'impedimento_situacao',
                    'impedimento_referencia_em', 'impedimento_origem'])::text
                FROM escrituradora.processamento_opt_in p ORDER BY id
                """).query(String.class).list()).containsExactlyElementsOf(informes);
        assertThat(jdbc.sql("SELECT to_jsonb(o)::text FROM escrituradora.opt_in_rde o").query(String.class).single()).isEqualTo(agregado);
        assertThat(jdbc.sql("SELECT to_jsonb(a)::text FROM escrituradora.autorizacao_consulta a").query(String.class).single())
                .isEqualTo(autorizacao);
        var recuperado = new RepositorioOptIn(jdbc).buscarPorId(optIn).orElseThrow().optIn();
        assertThat(recuperado.estado()).isEqualTo(OptIn.Estado.CANCELADO);
        assertThat(recuperado.cancelamento().orElseThrow().autor()).isEqualTo(OptIn.AutorCancelamento.SACADOR);

        var historicoSemReferencia = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO escrituradora.opt_in_rde
                SELECT (jsonb_populate_record(NULL::escrituradora.opt_in_rde,
                    to_jsonb(o) || jsonb_build_object('id', CAST(:novo AS uuid), 'identificador_externo', NULL))).*
                FROM escrituradora.opt_in_rde o WHERE id = :original
                """).param("novo", historicoSemReferencia).param("original", optIn).update();
        jdbc.sql("""
                INSERT INTO escrituradora.processamento_opt_in (
                    id, tipo, opt_in_alvo_id, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    recebido_em, estado, tentativas, reservado_em, concluido_em, efetivado_em,
                    impedimento_situacao, impedimento_referencia_em, impedimento_origem)
                SELECT gen_random_uuid(), 'OPT_OUT_SACADOR', id, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    cancelamento_efetivado_em, 'CONCLUIDO', 1, cancelamento_efetivado_em, cancelamento_efetivado_em,
                    cancelamento_efetivado_em, 'AUSENCIA_COMPROVADA', cancelamento_efetivado_em, 'evidencia-ficticia'
                FROM escrituradora.opt_in_rde WHERE id = :id
                """).param("id", optIn).update();
        var estadosV6 = jdbc.sql("SELECT to_jsonb(p)::text FROM escrituradora.processamento_opt_in p ORDER BY id")
                .query(String.class).list();
        var checksumsV6 = checksums(v6);
        var v7 = configuracao.target("7").load();

        jdbc.sql("UPDATE escrituradora.opt_in_rde SET identificador_externo = '..' WHERE id = :id")
                .param("id", optIn).update();
        assertThatThrownBy(v7::migrate).hasStackTraceContaining("referências históricas de Opt-in incompatíveis");
        assertThat(jdbc.sql("SELECT identificador_externo FROM escrituradora.opt_in_rde WHERE id = :id")
                .param("id", optIn).query(String.class).single()).isEqualTo("..");
        jdbc.sql("UPDATE escrituradora.opt_in_rde SET identificador_externo = 'referencia-opaca' WHERE id = :id")
                .param("id", optIn).update();
        assertThat(v7.migrate().migrationsExecuted).isEqualTo(1);
        v7.validate();
        assertThat(checksums(v7)).startsWith(checksumsV6).hasSize(7);
        assertThat(jdbc.sql("""
                SELECT (to_jsonb(p) - 'identificador_externo')::text
                FROM escrituradora.processamento_opt_in p ORDER BY id
                """).query(String.class).list()).containsExactlyElementsOf(estadosV6);
        assertThat(jdbc.sql("SELECT identificador_externo FROM escrituradora.processamento_opt_in ORDER BY id")
                .query(String.class).list()).hasSize(7).doesNotHaveDuplicates().allMatch(id -> id.matches("[A-Za-z0-9_-]{20}"));
        assertThat(jdbc.sql("SELECT to_jsonb(o)::text FROM escrituradora.opt_in_rde o WHERE id = :id")
                .param("id", optIn).query(String.class).single()).isEqualTo(agregado);
        assertThat(jdbc.sql("SELECT identificador_externo FROM escrituradora.opt_in_rde WHERE id = :id")
                .param("id", historicoSemReferencia).query(String.class).single()).matches("[0-9a-f-]{36}")
                .isNotEqualTo(historicoSemReferencia.toString());
        assertThatThrownBy(() -> jdbc.sql("""
                UPDATE escrituradora.processamento_opt_in SET identificador_externo = 'Identificador0000001'
                """).update()).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    private static Integer[] checksums(Flyway flyway) {
        return Arrays.stream(flyway.info().applied()).filter(item -> item.getVersion() != null)
                .map(item -> item.getChecksum()).toArray(Integer[]::new);
    }
}
