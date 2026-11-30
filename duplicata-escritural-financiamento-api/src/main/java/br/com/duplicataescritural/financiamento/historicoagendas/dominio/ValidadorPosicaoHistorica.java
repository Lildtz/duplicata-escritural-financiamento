package br.com.duplicataescritural.financiamento.historicoagendas.dominio;

import java.time.DateTimeException;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.AgendaNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.ChaveAgenda;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.UniversoAgendas;

public class ValidadorPosicaoHistorica {
    private static final UUID UUID_NULO = new UUID(0, 0);
    private static final Pattern CNPJ_COMPLETO = Pattern.compile("[A-Z0-9]{12}[0-9]{2}");

    public ResultadoValidacao validar(PosicaoHistoricaAgendas posicao) {
        Objects.requireNonNull(posicao, "Posição histórica obrigatória");
        var motivos = EnumSet.noneOf(Motivo.class);
        if (posicao.completudeDeclarada() != CompletudeDeclarada.COMPLETA) {
            motivos.add(Motivo.COMPLETUDE_NAO_CONFIRMADA_PELA_ORIGEM);
        }
        if (!identificadorValido(posicao.origem()) || UUID_NULO.equals(posicao.idPosicao())) {
            motivos.add(Motivo.IDENTIFICADOR_INVALIDO);
        }
        try {
            posicao.dataComercial();
        } catch (DateTimeException falha) {
            motivos.add(Motivo.REFERENCIA_TEMPORAL_INCOERENTE);
        }

        var universo = posicao.universo();
        var idsAgendasEsperadas = validarExpectativas(universo, motivos);
        var idsAgendasRecebidas = new HashSet<String>();
        var idsDuplicatasRecebidas = new HashSet<UUID>();
        for (var agenda : posicao.agendasRecebidas()) {
            var chave = agenda.chave();
            validarChave(chave, universo.clientesCobertos(), motivos);
            if (!idsAgendasRecebidas.add(chave.idAgenda())) {
                motivos.add(Motivo.AGENDA_REPETIDA);
            }
            reconciliarAgenda(agenda, idsAgendasEsperadas, universo, motivos);
            for (var duplicata : agenda.duplicatas()) {
                var dados = duplicata.dados();
                if (UUID_NULO.equals(dados.idDuplicata())) {
                    motivos.add(Motivo.IDENTIFICADOR_INVALIDO);
                }
                if (!idsDuplicatasRecebidas.add(dados.idDuplicata())) {
                    motivos.add(Motivo.DUPLICATA_REPETIDA);
                }
                if (!cnpjValido(duplicata.cnpjSacador())
                        || !Objects.equals(chave.cnpjSacador(), duplicata.cnpjSacador())) {
                    motivos.add(Motivo.VINCULO_DUPLICATA_INVALIDO);
                }
                if (dados.escrituradaEm().isAfter(posicao.referenciaEm())) {
                    motivos.add(Motivo.REFERENCIA_TEMPORAL_INCOERENTE);
                }
            }
        }
        if (!idsAgendasRecebidas.containsAll(idsAgendasEsperadas)) {
            motivos.add(Motivo.AGENDA_ESPERADA_AUSENTE);
        }
        return new ResultadoValidacao(posicao, motivos);
    }

    private static Set<String> validarExpectativas(UniversoAgendas universo, Set<Motivo> motivos) {
        var clientes = universo.clientesCobertos();
        if (clientes.isEmpty() || clientes.stream().anyMatch(cliente -> !identificadorValido(cliente))) {
            motivos.add(Motivo.UNIVERSO_INVALIDO);
        }
        var idsEsperados = new HashSet<String>();
        var clientesComAgendas = new HashSet<String>();
        universo.quantidadesEsperadas().forEach((chave, quantidade) -> {
            validarChave(chave, clientes, motivos);
            clientesComAgendas.add(chave.clienteId());
            if (!idsEsperados.add(chave.idAgenda())) {
                motivos.add(Motivo.AGENDA_ESPERADA_REPETIDA);
            }
            if (quantidade < 0) {
                motivos.add(Motivo.QUANTIDADE_ESPERADA_INVALIDA);
            }
        });
        var clientesSemAgendas = universo.clientesSemAgendas();
        if (clientesSemAgendas.stream()
                .anyMatch(cliente -> !clientes.contains(cliente) || clientesComAgendas.contains(cliente))) {
            motivos.add(Motivo.DECLARACAO_SEM_AGENDAS_INVALIDA);
        }
        if (clientes.stream()
                .anyMatch(cliente -> !clientesComAgendas.contains(cliente) && !clientesSemAgendas.contains(cliente))) {
            motivos.add(Motivo.CLIENTE_SEM_COBERTURA_DECLARADA);
        }
        return idsEsperados;
    }

    private static void validarChave(ChaveAgenda chave, Set<String> clientes, Set<Motivo> motivos) {
        if (!identificadorValido(chave.idAgenda()) || !identificadorValido(chave.clienteId())
                || !cnpjValido(chave.cnpjSacador())) {
            motivos.add(Motivo.IDENTIFICADOR_INVALIDO);
        }
        if (chave.clienteId() == null || !clientes.contains(chave.clienteId())) {
            motivos.add(Motivo.VINCULO_AGENDA_INVALIDO);
        }
    }

    private static void reconciliarAgenda(AgendaNaPosicao agenda, Set<String> idsEsperados, UniversoAgendas universo,
            Set<Motivo> motivos) {
        var chave = agenda.chave();
        var quantidadeEsperada = universo.quantidadesEsperadas().get(chave);
        if (quantidadeEsperada == null) {
            motivos.add(idsEsperados.contains(chave.idAgenda())
                    ? Motivo.VINCULO_AGENDA_INVALIDO : Motivo.AGENDA_INESPERADA);
            return;
        }
        int quantidadeRecebida = agenda.duplicatas().size();
        if (quantidadeRecebida < quantidadeEsperada) {
            motivos.add(Motivo.QUANTIDADE_INSUFICIENTE);
        } else if (quantidadeEsperada >= 0 && quantidadeRecebida > quantidadeEsperada) {
            motivos.add(Motivo.QUANTIDADE_EXCEDENTE);
        }
    }

    private static boolean identificadorValido(String identificador) {
        return identificador != null && !identificador.isBlank() && identificador.equals(identificador.strip());
    }

    private static boolean cnpjValido(String cnpj) {
        return cnpj != null && CNPJ_COMPLETO.matcher(cnpj).matches();
    }

    public enum Estado { VALIDA, INCOMPLETA, INCONSISTENTE }

    public enum Motivo {
        COMPLETUDE_NAO_CONFIRMADA_PELA_ORIGEM(Estado.INCOMPLETA, false),
        AGENDA_ESPERADA_AUSENTE(Estado.INCOMPLETA, true),
        QUANTIDADE_INSUFICIENTE(Estado.INCOMPLETA, true),
        CLIENTE_SEM_COBERTURA_DECLARADA(Estado.INCOMPLETA, true),
        AGENDA_INESPERADA(Estado.INCONSISTENTE, true),
        QUANTIDADE_EXCEDENTE(Estado.INCONSISTENTE, true),
        AGENDA_REPETIDA(Estado.INCONSISTENTE, true),
        AGENDA_ESPERADA_REPETIDA(Estado.INCONSISTENTE, true),
        DUPLICATA_REPETIDA(Estado.INCONSISTENTE, true),
        IDENTIFICADOR_INVALIDO(Estado.INCONSISTENTE, true),
        UNIVERSO_INVALIDO(Estado.INCONSISTENTE, true),
        DECLARACAO_SEM_AGENDAS_INVALIDA(Estado.INCONSISTENTE, true),
        QUANTIDADE_ESPERADA_INVALIDA(Estado.INCONSISTENTE, true),
        VINCULO_AGENDA_INVALIDO(Estado.INCONSISTENTE, true),
        VINCULO_DUPLICATA_INVALIDO(Estado.INCONSISTENTE, true),
        REFERENCIA_TEMPORAL_INCOERENTE(Estado.INCONSISTENTE, false);

        private final Estado estado;
        private final boolean impedeReconciliacao;

        Motivo(Estado estado, boolean impedeReconciliacao) {
            this.estado = estado;
            this.impedeReconciliacao = impedeReconciliacao;
        }
    }

    public static final class ResultadoValidacao {
        private final CompletudeDeclarada completudeDeclarada;
        private final boolean coberturaReconciliada;
        private final Estado estado;
        private final List<Motivo> motivos;
        private final Optional<PosicaoHistoricaAgendas> posicaoValidada;

        private ResultadoValidacao(PosicaoHistoricaAgendas posicao, Set<Motivo> motivos) {
            this.completudeDeclarada = posicao.completudeDeclarada();
            this.coberturaReconciliada = motivos.stream().noneMatch(motivo -> motivo.impedeReconciliacao);
            this.estado = motivos.stream().anyMatch(motivo -> motivo.estado == Estado.INCONSISTENTE)
                    ? Estado.INCONSISTENTE : motivos.isEmpty() ? Estado.VALIDA : Estado.INCOMPLETA;
            this.motivos = List.copyOf(motivos);
            this.posicaoValidada = estado == Estado.VALIDA ? Optional.of(posicao) : Optional.empty();
        }

        public CompletudeDeclarada completudeDeclarada() {
            return completudeDeclarada;
        }

        public boolean coberturaReconciliada() {
            return coberturaReconciliada;
        }

        public boolean consistente() {
            return estado != Estado.INCONSISTENTE;
        }

        public Estado estado() {
            return estado;
        }

        public List<Motivo> motivos() {
            return motivos;
        }

        public Optional<PosicaoHistoricaAgendas> posicaoValidada() {
            return posicaoValidada;
        }
    }
}
