package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.intencaofinanciamento.RevisaoIntencao.Estado;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Atendido;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Pedido;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Transactional(propagation = Propagation.NEVER)
public class ServicoRegistroIntencao {
    private static final Duration VIGENCIA = Duration.ofMinutes(15);
    private static final long ORCAMENTO_CONFIRMACAO_NANOS = Duration.ofSeconds(20).toNanos();

    private final ServicoPlanejamentoFinanciamento planejamento;
    private final RevisoesIntencao revisoes;
    private final TransactionTemplate transacao;
    private final JsonMapper json;
    private final List<VinculoIntencao> vinculos;

    ServicoRegistroIntencao(ServicoPlanejamentoFinanciamento planejamento, RevisoesIntencao revisoes,
            PlatformTransactionManager transacoes, JsonMapper json, List<VinculoIntencao> vinculos) {
        this.planejamento = planejamento;
        this.revisoes = revisoes;
        transacao = new TransactionTemplate(transacoes);
        transacao.setTimeout(5);
        this.json = json;
        this.vinculos = List.copyOf(vinculos);
    }

    public List<String> agendasDoOperador(Operador operador) {
        return vinculos.stream().filter(vinculo -> vinculo.operador().equals(operador))
                .map(VinculoIntencao::referenciaAgenda).sorted().toList();
    }

    public RevisaoPreparada preparar(Operador operador, String referenciaAgenda, List<String> iuds, Pedido pedido) {
        var vinculo = autorizar(operador, referenciaAgenda);
        var conteudo = planejar(vinculo, iuds, pedido);
        var agora = agora();
        var revisao = revisoes.save(new RevisaoIntencao(operador, vinculo, json.writeValueAsString(conteudo),
                agora, agora.plus(VIGENCIA)));
        return new RevisaoPreparada(revisao.id, revisao.expiraEm, conteudo);
    }

    public Confirmacao confirmar(Operador operador, String referenciaAgenda, UUID id) {
        var vinculo = autorizar(operador, referenciaAgenda);
        var previa = buscar(operador, vinculo, id, false);
        if (previa.estado == Estado.REGISTRADA) {
            return new Confirmacao(protocolo(previa), true);
        }
        exigirRevisaoVigente(previa, agora());
        var inicio = System.nanoTime();
        var exibida = json.readValue(previa.conteudo, RevisaoPlanejamento.class);
        var atual = planejar(vinculo, exibida.iudsSolicitados(), exibida.premissas().pedido());
        if (!exibida.equals(atual)) {
            throw new Bloqueio(Motivo.REVISAO_DIVERGENTE);
        }

        return transacao.execute(status -> {
            var revisao = buscar(operador, autorizar(operador, referenciaAgenda), id, true);
            if (revisao.estado == Estado.REGISTRADA) {
                return new Confirmacao(protocolo(revisao), true);
            }
            var agora = agora();
            exigirRevisaoVigente(revisao, agora);
            if (System.nanoTime() - inicio >= ORCAMENTO_CONFIRMACAO_NANOS) {
                throw new Bloqueio(Motivo.PRAZO_CONFIRMACAO_EXCEDIDO);
            }
            revisao.estado = Estado.REGISTRADA;
            revisao.confirmadaEm = agora;
            return new Confirmacao(protocolo(revisao), false);
        });
    }

    public void cancelar(Operador operador, String referenciaAgenda, UUID id) {
        transacao.executeWithoutResult(status -> {
            var revisao = buscar(operador, autorizar(operador, referenciaAgenda), id, true);
            if (revisao.estado != Estado.CANCELADA) {
                exigirRevisaoVigente(revisao, agora());
                revisao.estado = Estado.CANCELADA;
            }
        });
    }

    public Optional<Protocolo> recuperar(Operador operador, String referenciaAgenda, UUID id) {
        var revisao = buscar(operador, autorizar(operador, referenciaAgenda), id, false);
        return revisao.estado == Estado.REGISTRADA ? Optional.of(protocolo(revisao)) : Optional.empty();
    }

    private VinculoIntencao autorizar(Operador operador, String referencia) {
        return vinculos.stream().filter(vinculo -> vinculo.operador().equals(operador)
                && vinculo.referenciaAgenda().equals(referencia)).findFirst()
                .orElseThrow(() -> new Bloqueio(Motivo.RECURSO_INACESSIVEL));
    }

    private RevisaoIntencao buscar(Operador operador, VinculoIntencao vinculo, UUID id, boolean bloquear) {
        var referencia = vinculo.referenciaAgenda();
        var revisao = bloquear
                ? revisoes.findForUpdateByIdAndEmissorAndSujeitoAndReferenciaAgenda(id, operador.emissor(), operador.sujeito(), referencia)
                : revisoes.findByIdAndEmissorAndSujeitoAndReferenciaAgenda(id, operador.emissor(), operador.sujeito(), referencia);
        return revisao.filter(item -> item.mesmoVinculo(vinculo))
                .orElseThrow(() -> new Bloqueio(Motivo.RECURSO_INACESSIVEL));
    }

    private RevisaoPlanejamento planejar(VinculoIntencao vinculo, List<String> iuds, Pedido pedido) {
        try {
            var busca = planejamento.planejar(vinculo.recibo(), vinculo.cnpjSacador(), iuds, pedido);
            return switch (busca.estado()) {
                case NAO_ENCONTRADO, NAO_DISPONIVEL -> throw new Bloqueio(Motivo.RECURSO_INACESSIVEL);
                case LIMITE_ATINGIDO -> throw new Bloqueio(Motivo.CONSULTA_INDISPONIVEL);
                case ENCONTRADO -> switch (busca.valor()) {
                    case Atendido atendido -> RevisaoPlanejamento.de(atendido);
                    case ServicoPlanejamentoFinanciamento.InsuficienteNoRecorte ignorado ->
                            throw new Bloqueio(Motivo.INSUFICIENTE_NO_RECORTE);
                    case ServicoPlanejamentoFinanciamento.Indeterminado ignorado -> throw new Bloqueio(Motivo.INDETERMINADO);
                };
            };
        } catch (FalhaRegistradora falha) {
            switch (falha.motivo()) {
                case ACESSO_NEGADO, RECURSO_NAO_ENCONTRADO -> throw new Bloqueio(Motivo.RECURSO_INACESSIVEL);
                default -> throw falha;
            }
        }
    }

    private static void exigirRevisaoVigente(RevisaoIntencao revisao, Instant agora) {
        switch (revisao.estado) {
            case CANCELADA -> throw new Bloqueio(Motivo.CANCELADA);
            case REGISTRADA -> throw new Bloqueio(Motivo.JA_REGISTRADA);
            case EM_REVISAO -> {
                if (revisao.expiradaEm(agora)) {
                    throw new Bloqueio(Motivo.EXPIRADA);
                }
            }
        }
    }

    private Instant agora() {
        return Instant.EPOCH.plus(revisoes.agoraEmMicros(), ChronoUnit.MICROS);
    }

    private static Protocolo protocolo(RevisaoIntencao revisao) {
        return new Protocolo(revisao.id, revisao.confirmadaEm);
    }

    // Identidade fornecida exclusivamente por um adapter autenticado, quando houver um canal humano.
    public record Operador(String emissor, String sujeito) {
        public Operador {
            if (emissor == null || emissor.isBlank() || emissor.length() > 255
                    || sujeito == null || sujeito.isBlank() || sujeito.length() > 255) {
                throw new IllegalArgumentException("Identidade do operador inválida");
            }
        }
    }

    public record RevisaoPreparada(UUID id, Instant expiraEm, RevisaoPlanejamento conteudo) { }

    public record Protocolo(UUID id, Instant registradaEm) { }

    public record Confirmacao(Protocolo protocolo, boolean jaRegistrada) { }

    public enum Motivo {
        RECURSO_INACESSIVEL, CONSULTA_INDISPONIVEL, INSUFICIENTE_NO_RECORTE, INDETERMINADO, REVISAO_DIVERGENTE,
        EXPIRADA, CANCELADA, JA_REGISTRADA, PRAZO_CONFIRMACAO_EXCEDIDO
    }

    public static final class Bloqueio extends RuntimeException {
        private final Motivo motivo;

        Bloqueio(Motivo motivo) {
            super(motivo.name());
            this.motivo = motivo;
        }

        public Motivo motivo() { return motivo; }
    }
}
