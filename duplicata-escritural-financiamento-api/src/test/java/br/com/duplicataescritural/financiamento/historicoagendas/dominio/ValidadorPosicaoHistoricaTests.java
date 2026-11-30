package br.com.duplicataescritural.financiamento.historicoagendas.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.AgendaNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.ChaveAgenda;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.DuplicataNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.UniversoAgendas;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Estado;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Motivo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidadorPosicaoHistoricaTests {
    private static final Instant REFERENCIA = Instant.parse("2030-01-11T02:30:00Z");
    private static final ChaveAgenda AGENDA_A = new ChaveAgenda("cliente-a", "agenda-a", "11222333000181");
    private static final ChaveAgenda AGENDA_B = new ChaveAgenda("cliente-b", "agenda-b", "11222333000262");
    private static final Set<String> CLIENTES = Set.of("cliente-a", "cliente-b");
    private final ValidadorPosicaoHistorica validador = new ValidadorPosicaoHistorica();

    @Test
    void distingueAgendaSemDuplicatasDeAgendaAusenteMesmoComOrigemDeclarandoCompleta() {
        var completa = posicao(Map.of(AGENDA_A, 0), agenda(AGENDA_A));
        var ausente = posicao(Map.of(AGENDA_A, 0));

        var valido = validador.validar(completa);
        assertThat(valido.estado()).isEqualTo(Estado.VALIDA);
        assertThat(valido.coberturaReconciliada()).isTrue();
        assertThat(valido.consistente()).isTrue();
        assertThat(valido.posicaoValidada()).containsSame(completa);
        assertThat(valido.motivos()).isEmpty();

        var incompleto = validador.validar(ausente);
        assertThat(incompleto.completudeDeclarada()).isEqualTo(CompletudeDeclarada.COMPLETA);
        assertThat(incompleto.estado()).isEqualTo(Estado.INCOMPLETA);
        assertThat(incompleto.coberturaReconciliada()).isFalse();
        assertThat(incompleto.consistente()).isTrue();
        assertThat(incompleto.motivos()).containsExactly(Motivo.AGENDA_ESPERADA_AUSENTE);
        assertThat(incompleto.posicaoValidada()).isEmpty();
    }

    @Test
    void exigeCoberturaParaTodosOsClientesMesmoQuandoAsAgendasListadasReconciliam() {
        var universo = new UniversoAgendas(CLIENTES, Set.of(), Map.of(AGENDA_A, 1));
        var posicao = posicao(universo, agenda(AGENDA_A, duplicata(1, AGENDA_A, REFERENCIA)));

        assertClienteSemCobertura(posicao);
    }

    @Test
    void naoInfereQueClienteSemExpectativasEDadosRecebidosNaoPossuiAgendas() {
        assertClienteSemCobertura(posicao(Map.of()));
    }

    @Test
    void aceitaTodosOsClientesCobertosPorAgendasMesmoQuandoUmaAgendaTemZeroDuplicatas() {
        var universo = new UniversoAgendas(CLIENTES, Set.of(), Map.of(AGENDA_A, 1, AGENDA_B, 0));
        var posicao = posicao(universo, agenda(AGENDA_A, duplicata(1, AGENDA_A, REFERENCIA)), agenda(AGENDA_B));

        assertThat(validador.validar(posicao).posicaoValidada()).containsSame(posicao);
    }

    @Test
    void aceitaDeclaracaoExplicitaDeClienteSemAgendasJuntoDeAgendaComZeroDuplicatas() {
        var universo = new UniversoAgendas(CLIENTES, Set.of(AGENDA_B.clienteId()), Map.of(AGENDA_A, 0));
        var posicao = posicao(universo, agenda(AGENDA_A));

        var resultado = validador.validar(posicao);

        assertThat(resultado.estado()).isEqualTo(Estado.VALIDA);
        assertThat(resultado.coberturaReconciliada()).isTrue();
        assertThat(resultado.consistente()).isTrue();
        assertThat(resultado.motivos()).isEmpty();
        assertThat(resultado.posicaoValidada()).containsSame(posicao);
    }

    @Test
    void aceitaUniversoSemAgendasQuandoTodosOsClientesForemDeclaradosSemAgendas() {
        var posicao = posicao(new UniversoAgendas(CLIENTES, CLIENTES, Map.of()));

        assertThat(validador.validar(posicao).posicaoValidada()).containsSame(posicao);
    }

    @Test
    void rejeitaDeclaracaoSemAgendasParaClienteComAgendaEsperadaMesmoComQuantidadeZero() {
        var universo = new UniversoAgendas(CLIENTES, CLIENTES, Map.of(AGENDA_A, 0));

        assertInconsistencia(posicao(universo, agenda(AGENDA_A)), Motivo.DECLARACAO_SEM_AGENDAS_INVALIDA);
    }

    @Test
    void rejeitaDeclaracaoSemAgendasParaClienteForaDoUniverso() {
        var universo = new UniversoAgendas(CLIENTES, Set.of(AGENDA_B.clienteId(), "cliente-externo"),
                Map.of(AGENDA_A, 0));

        assertInconsistencia(posicao(universo, agenda(AGENDA_A)), Motivo.DECLARACAO_SEM_AGENDAS_INVALIDA);
    }

    @ParameterizedTest
    @EnumSource(value = CompletudeDeclarada.class, names = { "PARCIAL", "DESCONHECIDA" })
    void exigeDeclaracaoCompletaMesmoQuandoAsContagensReconciliam(CompletudeDeclarada declaracao) {
        var posicao = new PosicaoHistoricaAgendas(new UUID(0, 10), "origem-simulada", REFERENCIA,
                new UniversoAgendas(Set.of(AGENDA_A.clienteId()), Set.of(), Map.of(AGENDA_A, 0)),
                declaracao, List.of(agenda(AGENDA_A)));

        var resultado = validador.validar(posicao);

        assertThat(resultado.completudeDeclarada()).isEqualTo(declaracao);
        assertThat(resultado.estado()).isEqualTo(Estado.INCOMPLETA);
        assertThat(resultado.coberturaReconciliada()).isTrue();
        assertThat(resultado.consistente()).isTrue();
        assertThat(resultado.motivos()).containsExactly(Motivo.COMPLETUDE_NAO_CONFIRMADA_PELA_ORIGEM);
        assertThat(resultado.posicaoValidada()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "2, INCOMPLETA, QUANTIDADE_INSUFICIENTE",
            "0, INCONSISTENTE, QUANTIDADE_EXCEDENTE",
            "-1, INCONSISTENTE, QUANTIDADE_ESPERADA_INVALIDA"
    })
    void confrontaQuantidadeRecebidaComExpectativaIndependente(int esperadas, Estado estado, Motivo motivo) {
        var recebida = agenda(AGENDA_A, duplicata(1, AGENDA_A, REFERENCIA));

        var resultado = validador.validar(posicao(Map.of(AGENDA_A, esperadas), recebida));

        assertThat(resultado.estado()).isEqualTo(estado);
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.motivos()).containsExactly(motivo);
        assertThat(resultado.posicaoValidada()).isEmpty();
    }

    @Test
    void rejeitaAgendaInesperadaEReportaCoberturaFaltante() {
        var universo = new UniversoAgendas(CLIENTES, Set.of(AGENDA_B.clienteId()), Map.of(AGENDA_A, 0));
        var resultado = validador.validar(posicao(universo, agenda(AGENDA_B)));

        assertThat(resultado.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.motivos()).containsExactly(Motivo.AGENDA_ESPERADA_AUSENTE, Motivo.AGENDA_INESPERADA);
        assertThat(resultado.posicaoValidada()).isEmpty();
    }

    @Test
    void rejeitaAgendaRecebidaDuasVezes() {
        var resultado = validador.validar(posicao(Map.of(AGENDA_A, 0), agenda(AGENDA_A), agenda(AGENDA_A)));

        assertThat(resultado.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.motivos()).containsExactly(Motivo.AGENDA_REPETIDA);
        assertThat(resultado.posicaoValidada()).isEmpty();
    }

    @Test
    void rejeitaManifestoComIdDeAgendaRepetidoEmVinculosDistintos() {
        var chaveRepetida = new ChaveAgenda(AGENDA_B.clienteId(), AGENDA_A.idAgenda(), AGENDA_B.cnpjSacador());
        var universo = new UniversoAgendas(CLIENTES, Set.of(), Map.of(AGENDA_A, 0, chaveRepetida, 1));
        var resultado = validador.validar(posicao(universo, agenda(AGENDA_A)));

        assertThat(resultado.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.motivos()).containsExactly(Motivo.AGENDA_ESPERADA_REPETIDA);
    }

    @Test
    void rejeitaIdDeDuplicataRepetidoNaMesmaAgendaMesmoComContagemEsperada() {
        var item = duplicata(1, AGENDA_A, REFERENCIA);
        var posicao = posicao(Map.of(AGENDA_A, 2), agenda(AGENDA_A, item, item));

        assertInconsistencia(posicao, Motivo.DUPLICATA_REPETIDA);
    }

    @Test
    void rejeitaIdDeDuplicataRepetidoEntreAgendas() {
        var universo = new UniversoAgendas(CLIENTES, Set.of(), Map.of(AGENDA_A, 1, AGENDA_B, 1));
        var posicao = posicao(universo,
                agenda(AGENDA_A, duplicata(1, AGENDA_A, REFERENCIA)),
                agenda(AGENDA_B, duplicata(1, AGENDA_B, REFERENCIA)));

        assertInconsistencia(posicao, Motivo.DUPLICATA_REPETIDA);
    }

    @Test
    void permiteMesmoUuidEmObservacoesDePosicoesDiferentes() {
        var primeira = posicao(Map.of(AGENDA_A, 1), agenda(AGENDA_A, duplicata(1, AGENDA_A, REFERENCIA)));
        var posterior = new PosicaoHistoricaAgendas(new UUID(0, 11), primeira.origem(), REFERENCIA.plusSeconds(3600),
                primeira.universo(), primeira.completudeDeclarada(), primeira.agendasRecebidas());

        assertThat(validador.validar(primeira).posicaoValidada()).containsSame(primeira);
        assertThat(validador.validar(posterior).posicaoValidada()).containsSame(posterior);
    }

    @Test
    void rejeitaIdentificadoresInvalidos() {
        var chaveInvalida = new ChaveAgenda("cliente-a", " ", "11222333");
        assertInconsistencia(posicao(Map.of(chaveInvalida, 0), agenda(chaveInvalida)), Motivo.IDENTIFICADOR_INVALIDO);
        assertInconsistencia(posicao(Map.of(AGENDA_A, 1), agenda(AGENDA_A, duplicata(0, AGENDA_A, REFERENCIA))),
                Motivo.IDENTIFICADOR_INVALIDO);

        var posicao = new PosicaoHistoricaAgendas(new UUID(0, 0), "origem-simulada", REFERENCIA,
                new UniversoAgendas(Set.of(AGENDA_A.clienteId()), Set.of(), Map.of(AGENDA_A, 0)), CompletudeDeclarada.COMPLETA,
                List.of(agenda(AGENDA_A)));
        assertInconsistencia(posicao, Motivo.IDENTIFICADOR_INVALIDO);
    }

    @Test
    void rejeitaAgendaLigadaAClienteForaDoUniverso() {
        var foraDoUniverso = new ChaveAgenda("cliente-externo", "agenda-x", AGENDA_A.cnpjSacador());
        var universo = new UniversoAgendas(CLIENTES, CLIENTES, Map.of(foraDoUniverso, 0));
        assertInconsistencia(posicao(universo, agenda(foraDoUniverso)),
                Motivo.VINCULO_AGENDA_INVALIDO);
    }

    @Test
    void rejeitaMudancaDeClienteOuSacadorMesmoQuandoIdECQuantidadeConferem() {
        var clienteTrocado = new ChaveAgenda(AGENDA_B.clienteId(), AGENDA_A.idAgenda(), AGENDA_A.cnpjSacador());
        var sacadorTrocado = new ChaveAgenda(AGENDA_A.clienteId(), AGENDA_A.idAgenda(), AGENDA_B.cnpjSacador());
        var universo = new UniversoAgendas(CLIENTES, Set.of(AGENDA_B.clienteId()), Map.of(AGENDA_A, 0));
        assertInconsistencia(posicao(universo, agenda(clienteTrocado)), Motivo.VINCULO_AGENDA_INVALIDO);
        assertInconsistencia(posicao(universo, agenda(sacadorTrocado)), Motivo.VINCULO_AGENDA_INVALIDO);
    }

    @Test
    void rejeitaDuplicataDeOutroSacadorMesmoQuandoQuantidadeConfere() {
        var posicao = posicao(Map.of(AGENDA_A, 1), agenda(AGENDA_A, duplicata(1, AGENDA_B, REFERENCIA)));
        assertInconsistencia(posicao, Motivo.VINCULO_DUPLICATA_INVALIDO);
    }

    @Test
    void distingueContagensReconciliadasDeEscrituracaoPosteriorAReferencia() {
        var posicao = posicao(Map.of(AGENDA_A, 1),
                agenda(AGENDA_A, duplicata(1, AGENDA_A, REFERENCIA.plusNanos(1))));

        var resultado = validador.validar(posicao);

        assertThat(resultado.coberturaReconciliada()).isTrue();
        assertThat(resultado.consistente()).isFalse();
        assertThat(resultado.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultado.motivos()).containsExactly(Motivo.REFERENCIA_TEMPORAL_INCOERENTE);
        assertThat(resultado.posicaoValidada()).isEmpty();
    }

    @Test
    void preservaCopiasImutaveisDoManifestoEDosDadosRecebidos() {
        var clientes = new HashSet<>(CLIENTES);
        var clientesSemAgendas = new HashSet<>(Set.of(AGENDA_B.clienteId()));
        var esperadas = new HashMap<>(Map.of(AGENDA_A, 1));
        var duplicatas = new ArrayList<>(List.of(duplicata(1, AGENDA_A, REFERENCIA)));
        var agendas = new ArrayList<>(List.of(new AgendaNaPosicao(AGENDA_A, duplicatas)));
        var posicao = new PosicaoHistoricaAgendas(new UUID(0, 10), "origem-simulada", REFERENCIA,
                new UniversoAgendas(clientes, clientesSemAgendas, esperadas), CompletudeDeclarada.COMPLETA, agendas);

        clientes.clear();
        clientesSemAgendas.clear();
        esperadas.clear();
        duplicatas.clear();
        agendas.clear();

        assertThat(validador.validar(posicao).posicaoValidada()).containsSame(posicao);
        assertThat(posicao.universo().clientesCobertos()).containsExactlyInAnyOrderElementsOf(CLIENTES);
        assertThat(posicao.universo().clientesSemAgendas()).containsExactly(AGENDA_B.clienteId());
        assertThatThrownBy(() -> posicao.universo().clientesSemAgendas().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> posicao.universo().clientesCobertos().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> posicao.universo().quantidadesEsperadas().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> posicao.agendasRecebidas().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> posicao.agendasRecebidas().getFirst().duplicatas().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        var invalida = validador.validar(posicao(Map.of(AGENDA_A, 0)));
        assertThatThrownBy(() -> invalida.motivos().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    private void assertClienteSemCobertura(PosicaoHistoricaAgendas posicao) {
        var resultado = validador.validar(posicao);
        assertThat(resultado.completudeDeclarada()).isEqualTo(CompletudeDeclarada.COMPLETA);
        assertThat(resultado.estado()).isEqualTo(Estado.INCOMPLETA);
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.consistente()).isTrue();
        assertThat(resultado.motivos()).containsExactly(Motivo.CLIENTE_SEM_COBERTURA_DECLARADA);
        assertThat(resultado.posicaoValidada()).isEmpty();
    }

    private void assertInconsistencia(PosicaoHistoricaAgendas posicao, Motivo motivo) {
        var resultado = validador.validar(posicao);
        assertThat(resultado.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultado.consistente()).isFalse();
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.motivos()).containsExactly(motivo);
        assertThat(resultado.posicaoValidada()).isEmpty();
    }

    private static PosicaoHistoricaAgendas posicao(Map<ChaveAgenda, Integer> esperadas, AgendaNaPosicao... recebidas) {
        return posicao(new UniversoAgendas(Set.of(AGENDA_A.clienteId()), Set.of(), esperadas), recebidas);
    }

    private static PosicaoHistoricaAgendas posicao(UniversoAgendas universo, AgendaNaPosicao... recebidas) {
        return new PosicaoHistoricaAgendas(new UUID(0, 10), "origem-simulada", REFERENCIA,
                universo, CompletudeDeclarada.COMPLETA, List.of(recebidas));
    }

    private static AgendaNaPosicao agenda(ChaveAgenda chave, DuplicataNaPosicao... duplicatas) {
        return new AgendaNaPosicao(chave, List.of(duplicatas));
    }

    private static DuplicataNaPosicao duplicata(int id, ChaveAgenda chave, Instant escrituradaEm) {
        var dados = new DuplicataConsultada(new UUID(0, id), "DUP-" + id, "12ABC34501DE35",
                LocalDate.of(2030, 1, 10), new BigDecimal("100.00"), escrituradaEm);
        return new DuplicataNaPosicao(chave.cnpjSacador(), dados, SituacaoRegistro.ATIVA, SituacaoPagamento.EM_ABERTO,
                Comprometimento.SEM_COMPROMETIMENTO);
    }
}
