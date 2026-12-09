package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoAutorizacaoAgenda;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("local")
public class ServicoAgenda {
    private final RepositorioAgenda agendas;
    private final ServicoAutorizacaoAgenda autorizacoes;
    private final Clock relogio;

    public ServicoAgenda(RepositorioAgenda agendas, ServicoAutorizacaoAgenda autorizacoes, Clock relogio) {
        this.agendas = agendas;
        this.autorizacoes = autorizacoes;
        this.relogio = relogio;
    }

    @Transactional(timeout = 10)
    public ProcessamentoAgenda solicitar(Financiador financiador, String referenciaOptIn, ParametrosAgenda parametros) {
        if (referenciaOptIn == null || referenciaOptIn.isBlank()) {
            throw new IllegalArgumentException("Referência do Opt-in obrigatória");
        }
        var recebidoEm = relogio.instant().truncatedTo(ChronoUnit.MICROS);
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
}
