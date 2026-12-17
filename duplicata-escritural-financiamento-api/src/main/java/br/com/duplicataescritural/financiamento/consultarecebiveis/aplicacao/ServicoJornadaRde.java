package br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.PARAMETROS_INVALIDOS;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.RESPOSTA_INCOMPATIVEL;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;

public final class ServicoJornadaRde {
    private static final int MAX_IUDS_POR_LOTE = 10;
    private final GatewayRde gateway;
    private final LongSupplier nanos;
    private final Consumer<Duration> espera;

    public ServicoJornadaRde(GatewayRde gateway) {
        this(gateway, System::nanoTime, ServicoJornadaRde::aguardar);
    }

    ServicoJornadaRde(GatewayRde gateway, LongSupplier nanos, Consumer<Duration> espera) {
        this.gateway = gateway;
        this.nanos = nanos;
        this.espera = espera;
    }

    public Recibo informarOptIn(InformeOptIn informe) {
        return gateway.informarOptIn(informe);
    }

    public Recibo solicitarAgenda(SolicitacaoAgenda solicitacao) {
        return gateway.solicitarAgenda(solicitacao);
    }

    public Recibo solicitarOptOut(String idOptIn) {
        return gateway.solicitarOptOut(idOptIn);
    }

    public Acompanhamento<ProcessamentoOptIn> acompanharOptIn(Recibo recibo, Limites limites) {
        return acompanharComandoOptIn(recibo, TipoComandoOptIn.OPT_IN, null, limites);
    }

    public Acompanhamento<ProcessamentoOptIn> acompanharOptOut(Recibo recibo, String idOptIn, Limites limites) {
        return acompanharComandoOptIn(recibo, TipoComandoOptIn.OPT_OUT_FINANCIADOR, Objects.requireNonNull(idOptIn), limites);
    }

    public Acompanhamento<ProcessamentoAgenda> acompanharAgenda(Recibo recibo, Limites limites) {
        return acompanhar(recibo, limites, () -> {
            var processamento = gateway.consultarProcessamentoAgenda(recibo.idProcessamento());
            exigirResposta(recibo.idProcessamento().equals(processamento.idProcessamento()));
            return processamento;
        }, resposta -> resposta.estado() == EstadoProcessamentoAgenda.PROCESSANDO);
    }

    public Busca<OptIn> localizarOptIn(String cnpjFinanciador, String cnpjSacador, String idOptIn, Limites limites) {
        Objects.requireNonNull(idOptIn);
        return buscar(new Orcamento(limites), pagina -> gateway.consultarOptIns(cnpjFinanciador, cnpjSacador, pagina),
                optIn -> idOptIn.equals(optIn.idOptIn()));
    }

    public Busca<FotografiaConsultada> consultarFotografia(Recibo recibo, String cnpjSacador, String iud,
            LocalDate vencimento, Limites limites) {
        var orcamento = new Orcamento(limites);
        var busca = localizarResumoCarteira(recibo, cnpjSacador, orcamento);
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }
        if (!orcamento.iniciarConsulta()) return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
        var resumo = busca.valor();
        var duplicata = consultarIud(resumo, iud, vencimento, new Paginacao(1, limites.tamanhoPagina()));
        return new Busca<>(EstadoBusca.ENCONTRADO, new FotografiaConsultada(resumo, duplicata));
    }

    public Busca<FotografiaConsultadaPorIuds> consultarFotografiaPorIuds(Recibo recibo, String cnpjSacador,
            List<String> iuds, Limites limites) {
        var lote = validarLote(iuds);
        var orcamento = new Orcamento(limites);
        var busca = localizarResumoCarteira(recibo, cnpjSacador, orcamento);
        if (!orcamento.prazoVigente()) return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }

        var resumo = busca.valor();
        var pagina = new Paginacao(1, limites.tamanhoPagina());
        var consultas = new ArrayList<ConsultaIud>(lote.size());
        int encontrados = 0;
        var totalNominalEncontrado = BigDecimal.ZERO;
        for (var iud : lote) {
            if (!orcamento.iniciarConsulta()) return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
            var duplicata = consultarIud(resumo, iud, null, pagina);
            var itens = duplicata.duplicatas().itens();
            if (!itens.isEmpty()) {
                exigirResposta(itens.size() == 1 && iud.equals(itens.getFirst().iud()));
                encontrados++;
                exigirResposta(encontrados <= resumo.quantidadeDuplicatas());
                totalNominalEncontrado = totalNominalEncontrado.add(itens.getFirst().valorFace());
            }
            consultas.add(new ConsultaIud(iud, duplicata));
        }
        int comparacaoNominal = totalNominalEncontrado.compareTo(resumo.valorNominalTotal());
        boolean encontrouTodos = encontrados == resumo.quantidadeDuplicatas();
        exigirResposta(comparacaoNominal <= 0 && (!encontrouTodos || comparacaoNominal == 0));
        var fotografia = new FotografiaConsultadaPorIuds(resumo, consultas);
        if (!orcamento.prazoVigente()) return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
        return new Busca<>(EstadoBusca.ENCONTRADO, fotografia);
    }

    private Busca<ResumoCarteira> localizarResumoCarteira(Recibo recibo, String cnpjSacador, Orcamento orcamento) {
        Objects.requireNonNull(cnpjSacador);
        var busca = buscar(orcamento, gateway::listarAgendas, agenda -> recibo.idProcessamento().equals(agenda.idProcessamento()));
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }
        var agenda = busca.valor();
        if (agenda.estado() != EstadoAgenda.DISPONIVEL) {
            return new Busca<>(EstadoBusca.NAO_DISPONIVEL, null);
        }
        if (!orcamento.iniciarConsulta()) return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
        var detalhe = gateway.consultarAgenda(agenda.idAgenda(), new Paginacao(1, orcamento.limites.tamanhoPagina()));
        exigirResposta(agenda.idAgenda().equals(detalhe.idAgenda())
                && recibo.idProcessamento().equals(detalhe.idProcessamento()));
        var carteiras = detalhe.carteiras().itens();
        // O contrato local oferece uma única Carteira lógica na primeira página.
        exigirResposta(carteiras.size() == 1 && detalhe.carteiras().totalRegistros() == 1
                && cnpjSacador.equalsIgnoreCase(carteiras.getFirst().cnpjSacador()));
        var carteira = carteiras.getFirst();

        if (!orcamento.iniciarConsulta()) return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
        var resumo = gateway.consultarCarteira(agenda.idAgenda(), carteira.idCarteira());
        exigirResposta(agenda.idAgenda().equals(resumo.idAgenda()) && carteira.idCarteira().equals(resumo.idCarteira())
                && cnpjSacador.equalsIgnoreCase(resumo.cnpjSacador())
                && carteira.quantidadeDuplicatas() == resumo.quantidadeDuplicatas());
        return new Busca<>(EstadoBusca.ENCONTRADO, resumo);
    }

    private BuscaDuplicata consultarIud(ResumoCarteira resumo, String iud, LocalDate vencimento, Paginacao pagina) {
        var duplicata = gateway.consultarDuplicata(resumo.idAgenda(), resumo.idCarteira(), iud, vencimento, pagina);
        exigirResposta(resumo.fotografia().referenciaEm().equals(duplicata.fotografia().referenciaEm())
                && resumo.fotografia().versao() == duplicata.fotografia().versao());
        return duplicata;
    }

    private static List<String> validarLote(List<String> iuds) {
        if (iuds == null || iuds.isEmpty() || iuds.size() > MAX_IUDS_POR_LOTE) {
            throw new FalhaRegistradora(PARAMETROS_INVALIDOS);
        }
        var lote = new ArrayList<>(iuds);
        var distintos = new HashSet<String>();
        for (var iud : lote) {
            if (iud == null || !iud.matches("[0-9]{20}") || !distintos.add(iud)) {
                throw new FalhaRegistradora(PARAMETROS_INVALIDOS);
            }
        }
        return lote;
    }

    private Acompanhamento<ProcessamentoOptIn> acompanharComandoOptIn(Recibo recibo, TipoComandoOptIn tipo,
            String alvo, Limites limites) {
        return acompanhar(recibo, limites, () -> gateway.consultarProcessamentoOptIn(recibo.idProcessamento())
                .map(resposta -> {
                    exigirResposta(recibo.idProcessamento().equals(resposta.idProcessamento()) && resposta.tipo() == tipo);
                    if (resposta.estado() == EstadoComandoOptIn.CONCLUIDO) {
                        exigirResposta(resposta.idOptIn() != null && (alvo == null || alvo.equals(resposta.idOptIn())));
                    }
                    return resposta;
                }).orElse(null), resposta -> resposta.estado() == EstadoComandoOptIn.EM_PROCESSAMENTO);
    }

    private <T> Acompanhamento<T> acompanhar(Recibo recibo, Limites limites, Supplier<T> consultar, Predicate<T> pendente) {
        var orcamento = new Orcamento(limites);
        T ultimaResposta = null;
        while (orcamento.iniciarConsulta()) {
            var resposta = consultar.get();
            if (resposta == null) return new Acompanhamento<>(recibo, EstadoAcompanhamento.NAO_VISIVEL, null);
            if (!pendente.test(resposta)) return new Acompanhamento<>(recibo, EstadoAcompanhamento.TERMINAL, resposta);
            ultimaResposta = resposta;
            if (!orcamento.podeAguardar()) break;
            espera.accept(limites.intervalo());
        }
        return new Acompanhamento<>(recibo, EstadoAcompanhamento.LIMITE_ATINGIDO, ultimaResposta);
    }

    private <T> Busca<T> buscar(Orcamento orcamento, Function<Paginacao, Pagina<T>> consultar, Predicate<T> corresponde) {
        int pagina = 1;
        while (orcamento.iniciarConsulta()) {
            var resposta = consultar.apply(new Paginacao(pagina, orcamento.limites.tamanhoPagina()));
            var itens = resposta.itens().stream().filter(corresponde).limit(2).toList();
            exigirResposta(itens.size() <= 1);
            if (!itens.isEmpty()) return new Busca<>(EstadoBusca.ENCONTRADO, itens.getFirst());
            if (pagina >= resposta.totalPaginas()) return new Busca<>(EstadoBusca.NAO_ENCONTRADO, null);
            if (pagina == Integer.MAX_VALUE) break;
            pagina++;
        }
        return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
    }

    private static void exigirResposta(boolean valida) {
        if (!valida) throw new FalhaRegistradora(RESPOSTA_INCOMPATIVEL);
    }

    private static void aguardar(Duration intervalo) {
        try {
            Thread.sleep(intervalo);
        } catch (InterruptedException interrompida) {
            Thread.currentThread().interrupt();
            throw new CancellationException("Acompanhamento RDE interrompido");
        }
    }

    public record Limites(Duration prazo, Duration intervalo, int maxConsultas, int tamanhoPagina) {
        public Limites {
            // Mantém a aritmética monotônica representável em nanossegundos.
            var maximo = Duration.ofNanos(Long.MAX_VALUE);
            if (prazo == null || prazo.isNegative() || prazo.isZero() || prazo.compareTo(maximo) > 0
                    || intervalo == null || intervalo.isNegative() || intervalo.isZero() || intervalo.compareTo(prazo) > 0
                    || maxConsultas < 1 || tamanhoPagina < 1 || tamanhoPagina > 100) {
                throw new IllegalArgumentException("Limites da jornada RDE inválidos");
            }
        }
    }

    public enum EstadoAcompanhamento { TERMINAL, NAO_VISIVEL, LIMITE_ATINGIDO }
    public record Acompanhamento<T>(Recibo recibo, EstadoAcompanhamento estado, T processamento) { }

    public enum EstadoBusca { ENCONTRADO, NAO_ENCONTRADO, NAO_DISPONIVEL, LIMITE_ATINGIDO }
    public record Busca<T>(EstadoBusca estado, T valor) { }
    public record FotografiaConsultada(ResumoCarteira carteira, BuscaDuplicata duplicata) { }
    public record ConsultaIud(String iud, BuscaDuplicata busca) { }
    public record FotografiaConsultadaPorIuds(ResumoCarteira carteira, List<ConsultaIud> consultas) {
        public FotografiaConsultadaPorIuds { consultas = List.copyOf(consultas); }
    }

    private final class Orcamento {
        private final Limites limites;
        private final long iniciouEm = nanos.getAsLong();
        private int consultas;

        private Orcamento(Limites limites) {
            this.limites = limites;
        }

        private boolean iniciarConsulta() {
            if (consultas >= limites.maxConsultas() || !prazoVigente()) return false;
            consultas++;
            return true;
        }

        private boolean podeAguardar() {
            return consultas < limites.maxConsultas() && restante() > limites.intervalo().toNanos();
        }

        private boolean prazoVigente() {
            return restante() > 0;
        }

        private long restante() {
            return limites.prazo().toNanos() - (nanos.getAsLong() - iniciouEm);
        }
    }
}
