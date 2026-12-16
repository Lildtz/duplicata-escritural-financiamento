package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaCadastroSacador;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local")
@Transactional(propagation = Propagation.MANDATORY)
public class ServicoAutorizacaoAgenda {
    private final RepositorioOptIn optIns;
    private final ConsultaCadastroSacador cadastroSacador;
    private final FonteTempoOperacional tempo;

    public ServicoAutorizacaoAgenda(RepositorioOptIn optIns, ConsultaCadastroSacador cadastroSacador,
            FonteTempoOperacional tempo) {
        this.optIns = optIns;
        this.cadastroSacador = cadastroSacador;
        this.tempo = tempo;
    }

    public <T> T comOptInAutorizado(String referencia, Financiador financiador, Cnpj cnpjSacador,
            Abrangencia abrangencia, Function<Autorizacao, T> operacao) {
        var optIn = optIns.compartilharDoTitular(identidade(financiador), referencia)
                .orElseThrow(ServicoAutorizacaoAgenda::indisponivel).optIn();
        var sacador = optIn.dados().sacador();
        if (!sacador.cnpj().equals(cnpjSacador)) {
            throw indisponivel();
        }
        return executar(optIn, financiador, sacador, abrangencia, operacao);
    }

    public <T> T comOptInOriginal(UUID optInId, Financiador financiador, Sacador sacador,
            Abrangencia abrangencia, Function<Autorizacao, T> operacao) {
        var optIn = optIns.compartilharDoTitular(identidade(financiador), optInId)
                .orElseThrow(ServicoAutorizacaoAgenda::indisponivel).optIn();
        return executar(optIn, financiador, sacador, abrangencia, operacao);
    }

    public Set<Vinculo> vinculosAtivos(Financiador financiador, Collection<Vinculo> vinculos) {
        var titular = identidade(financiador);
        var concessoes = new HashMap<UUID, OptIn>();
        vinculos.stream().map(Vinculo::id).distinct().sorted(Comparator.comparing(UUID::toString)).forEach(id ->
                optIns.compartilharDoTitular(titular, id).ifPresent(encontrado -> {
                    var optIn = encontrado.optIn();
                    var sacador = optIn.dados().sacador();
                    if (cadastroSacador.habilitado(sacador.id(), sacador.cnpj())) {
                        concessoes.put(id, optIn);
                    }
                }));
        var decisaoEm = tempo.agora().truncatedTo(ChronoUnit.MICROS);
        return vinculos.stream().filter(vinculo -> {
            var optIn = concessoes.get(vinculo.id());
            return optIn != null && optIn.autoriza(financiador, vinculo.sacador(), Abrangencia.AGENDA_ATIVA, decisaoEm);
        }).collect(Collectors.toUnmodifiableSet());
    }

    public record Vinculo(UUID id, Sacador sacador) { }

    private <T> T executar(OptIn optIn, Financiador financiador, Sacador sacador, Abrangencia abrangencia,
            Function<Autorizacao, T> operacao) {
        if (!optIn.dados().sacador().equals(sacador)) {
            throw indisponivel();
        }
        var autorizacao = new Autorizacao(optIn, financiador, sacador, abrangencia, cadastroSacador, tempo);
        try {
            autorizacao.revalidar();
            return operacao.apply(autorizacao);
        } finally {
            autorizacao.aberta = false;
        }
    }

    private static IdentidadeOptIn identidade(Financiador financiador) {
        return new IdentidadeOptIn(ProcessamentoOptIn.Papel.FINANCIADOR, financiador.id(), financiador.documento());
    }

    private static AcessoOptIn indisponivel() {
        return new AcessoOptIn(AcessoOptIn.Motivo.NAO_ENCONTRADO);
    }

    public static final class Autorizacao {
        private final OptIn optIn;
        private final Financiador financiador;
        private final Sacador sacador;
        private final Abrangencia abrangencia;
        private final ConsultaCadastroSacador cadastroSacador;
        private final FonteTempoOperacional tempo;
        private final Thread proprietaria = Thread.currentThread();
        private boolean aberta = true;

        private Autorizacao(OptIn optIn, Financiador financiador, Sacador sacador, Abrangencia abrangencia,
                ConsultaCadastroSacador cadastroSacador, FonteTempoOperacional tempo) {
            this.optIn = optIn;
            this.financiador = financiador;
            this.sacador = sacador;
            this.abrangencia = abrangencia;
            this.cadastroSacador = cadastroSacador;
            this.tempo = tempo;
        }

        public UUID optInId() { return optIn.id(); }
        public Sacador sacador() { return sacador; }

        // O chamador deve manter a mesma transação durante toda a operação.
        public Instant revalidar() {
            if (Thread.currentThread() != proprietaria || !aberta) {
                throw new IllegalStateException("Revalidação fora da operação protegida");
            }
            if (!cadastroSacador.habilitado(sacador.id(), sacador.cnpj())) {
                throw indisponivel();
            }
            var decisaoEm = tempo.agora().truncatedTo(ChronoUnit.MICROS);
            if (!optIn.autoriza(financiador, sacador, abrangencia, decisaoEm)) {
                throw new AcessoOptIn(AcessoOptIn.Motivo.NEGADO);
            }
            return decisaoEm;
        }
    }
}
