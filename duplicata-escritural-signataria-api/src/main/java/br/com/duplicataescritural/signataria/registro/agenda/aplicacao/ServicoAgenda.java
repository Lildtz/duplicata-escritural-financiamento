package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraNominal.SelecaoDuplicata;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.FotografiaFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda.FotografiaCarteira;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoAutorizacaoAgenda;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoAutorizacaoAgenda.Vinculo;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local")
public class ServicoAgenda {
    private final RepositorioAgenda agendas;
    private final ServicoAutorizacaoAgenda autorizacoes;
    private final FonteTempoOperacional tempo;

    public ServicoAgenda(RepositorioAgenda agendas, ServicoAutorizacaoAgenda autorizacoes, FonteTempoOperacional tempo) {
        this.agendas = agendas;
        this.autorizacoes = autorizacoes;
        this.tempo = tempo;
    }

    @Transactional(timeout = 10)
    public ProcessamentoAgenda solicitar(Financiador financiador, String referenciaOptIn, ParametrosAgenda parametros) {
        if (referenciaOptIn == null || referenciaOptIn.isBlank()) {
            throw new IllegalArgumentException("Referência do Opt-in obrigatória");
        }
        var recebidoEm = tempo.agora().truncatedTo(ChronoUnit.MICROS);
        return autorizacoes.comOptInAutorizado(referenciaOptIn, financiador, parametros.cnpjSacador(), parametros.abrangencia(),
                autorizacao -> {
                    var processo = agendas.incluir(UUID.randomUUID(), autorizacao.optInId(), financiador,
                            autorizacao.sacador(), parametros, recebidoEm);
                    autorizacao.revalidar();
                    return processo;
                });
    }

    @Transactional(readOnly = true, timeout = 10)
    public Optional<ProcessamentoAgenda> consultarProcessamento(Financiador financiador, String referenciaProcessamento) {
        return agendas.buscarDoFinanciador(financiador, referenciaProcessamento);
    }

    @Transactional(timeout = 10)
    public Pagina listar(Financiador financiador, int pagina, int tamanho) {
        var candidatas = agendas.listarDoFinanciador(financiador);
        var autorizadas = autorizacoes.vinculosAtivos(financiador, candidatas.stream().map(ServicoAgenda::vinculo).toList());
        var visiveis = candidatas.stream().filter(agenda -> autorizadas.contains(vinculo(agenda))).toList();
        var inicio = (int) Math.min((pagina - 1L) * tamanho, visiveis.size());
        var fim = (int) Math.min(inicio + (long) tamanho, visiveis.size());
        return new Pagina(visiveis.subList(inicio, fim), visiveis.size());
    }

    @Transactional(timeout = 10)
    public Optional<Detalhe> detalhar(Financiador financiador, String referencia) {
        return agendas.buscarAgendaConcluida(financiador, referencia).map(agenda ->
                consultarComOptInOriginal(financiador, agenda, fotografia ->
                        new Detalhe(fotografia, agendas.consultarCarteira(fotografia.id()))));
    }

    @Transactional(timeout = 10)
    public Optional<CarteiraNominal> consultarCarteiraNominal(Financiador financiador, String idAgenda, String idCarteira) {
        return buscarCarteiraConcluida(financiador, idAgenda, idCarteira).map(agenda ->
                consultarComOptInOriginal(financiador, agenda, this::projetarCarteiraNominal));
    }

    @Transactional(timeout = 10)
    public Optional<CarteiraFinanceira> consultarCarteiraFinanceira(Financiador financiador, String idAgenda,
            String idCarteira) {
        return buscarCarteiraConcluida(financiador, idAgenda, idCarteira).map(agenda ->
                consultarComOptInOriginal(financiador, agenda, this::projetarCarteiraFinanceira));
    }

    @Transactional(timeout = 10)
    public Optional<SelecaoDuplicata> consultarDuplicataDaCarteira(Financiador financiador, String idAgenda,
            String idCarteira, String iud) {
        return buscarCarteiraConcluida(financiador, idAgenda, idCarteira).flatMap(agenda ->
                consultarComOptInOriginal(financiador, agenda, fotografia ->
                        agendas.buscarDuplicataMaterializada(fotografia.id(), fotografia.sacador().cnpj(), iud)
                                .map(duplicata -> new SelecaoDuplicata(projetarCarteiraNominal(fotografia), duplicata))));
    }

    @Transactional(timeout = 10)
    public Optional<ConsultaCarteira> consultarCarteira(Financiador financiador, String idAgenda, String idCarteira,
            Optional<String> iud) {
        return buscarCarteiraConcluida(financiador, idAgenda, idCarteira).map(agenda ->
                consultarComOptInOriginal(financiador, agenda, fotografia -> {
                    var nominal = projetarCarteiraNominal(fotografia);
                    var financeira = projetarCarteiraFinanceira(fotografia);
                    var selecao = iud.flatMap(referencia -> agendas.buscarDuplicataMaterializada(
                            fotografia.id(), fotografia.sacador().cnpj(), referencia))
                            .map(item -> comporDuplicata(nominal, financeira, item));
                    return new ConsultaCarteira(nominal, financeira, selecao);
                }));
    }

    private CarteiraFinanceira projetarCarteiraFinanceira(ProcessamentoAgenda agenda) {
        return CarteiraFinanceira.projetar(agenda, agendas.consultarRecorteFinanceiro(agenda));
    }

    private static DuplicataDaCarteira comporDuplicata(CarteiraNominal nominal, CarteiraFinanceira financeira,
            CarteiraNominal.DuplicataMaterializada duplicata) {
        var unidadeNominal = nominal.unidades().stream().filter(u -> u.chave().equals(duplicata.unidade())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Unidade nominal ausente na fotografia"));
        var unidadeFinanceira = financeira.unidadesRepresentadas().stream()
                .filter(u -> u.chave().equals(duplicata.unidade())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Unidade financeira ausente na fotografia"));
        var itemFinanceiro = unidadeFinanceira.itens().stream().filter(i -> i.iud().equals(duplicata.iud())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Item financeiro ausente na fotografia"));
        return new DuplicataDaCarteira(duplicata, unidadeNominal, unidadeFinanceira.totais(), itemFinanceiro.evidencia());
    }

    private CarteiraNominal projetarCarteiraNominal(ProcessamentoAgenda agenda) {
        var sacador = agenda.sacador().cnpj();
        var unidades = agendas.agruparUnidadesNominais(agenda.id(), sacador);
        var quantidade = unidades.stream().mapToLong(CarteiraNominal.Unidade::quantidadeDuplicatas).sum();
        var totalNominal = unidades.stream().map(CarteiraNominal.Unidade::valorNominalTotal)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);
        return new CarteiraNominal(agenda.referencias().agenda(), agenda.referencias().carteira(), sacador,
                agenda.referenciaRecebiveisEm(), quantidade, totalNominal, unidades);
    }

    private Optional<ProcessamentoAgenda> buscarCarteiraConcluida(Financiador financiador, String idAgenda, String idCarteira) {
        return agendas.buscarAgendaConcluida(financiador, idAgenda)
                .filter(agenda -> agenda.referencias().carteira().equals(idCarteira));
    }

    private <T> T consultarComOptInOriginal(Financiador financiador, ProcessamentoAgenda agenda,
            Function<ProcessamentoAgenda, T> consulta) {
        return autorizacoes.comOptInOriginal(agenda.optInId(), financiador, agenda.sacador(),
                agenda.parametros().abrangencia(), autorizacao -> {
                    var resultado = consulta.apply(agenda);
                    autorizacao.revalidar();
                    return resultado;
                });
    }

    private static Vinculo vinculo(ProcessamentoAgenda agenda) {
        return new Vinculo(agenda.optInId(), agenda.sacador());
    }

    public record Pagina(List<ProcessamentoAgenda> agendas, int total) { }
    public record Detalhe(ProcessamentoAgenda agenda, FotografiaCarteira carteira) { }
    public record ConsultaCarteira(CarteiraNominal nominal, CarteiraFinanceira financeira,
            Optional<DuplicataDaCarteira> duplicata) { }
    public record DuplicataDaCarteira(CarteiraNominal.DuplicataMaterializada item, CarteiraNominal.Unidade unidade,
            CarteiraFinanceira.Totais totaisUnidade, FotografiaFinanceira evidencia) { }
}
