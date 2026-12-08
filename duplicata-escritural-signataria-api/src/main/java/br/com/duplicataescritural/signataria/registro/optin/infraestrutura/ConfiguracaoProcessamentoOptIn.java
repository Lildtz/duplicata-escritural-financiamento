package br.com.duplicataescritural.signataria.registro.optin.infraestrutura;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.FonteAnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.FonteImpedimentoOptOut;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.PoliticaProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut.Situacao;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("local")
@EnableConfigurationProperties(PoliticaProcessamentoOptIn.class)
public class ConfiguracaoProcessamentoOptIn {

    @Bean
    FonteImpedimentoOptOut fonteImpedimentoOptOut(Environment ambiente) {
        var fatos = Binder.get(ambiente)
                .bind("signataria.opt-in.impedimentos", Bindable.listOf(FatoImpedimento.class),
                        new NoUnboundElementsBindHandler(BindHandler.DEFAULT))
                .orElseGet(List::of);
        var porChave = new HashMap<ChaveImpedimento, FatoImpedimento>();
        for (var fato : fatos) {
            if (porChave.putIfAbsent(fato.chave(), fato) != null) {
                throw new IllegalArgumentException("Impedimento local duplicado para o Financiador e a raiz do Sacador");
            }
        }
        var catalogo = Map.copyOf(porChave);
        return (financiador, raiz, instante) -> Optional.ofNullable(catalogo.get(new ChaveImpedimento(financiador, raiz)))
                .filter(fato -> fato.aplicavelEm(instante)).map(fato -> fato.evidenciaEm(instante));
    }

    @Bean
    FonteAnuenciaOptIn fonteAnuenciaOptIn(Environment ambiente) {
        var evidencias = Binder.get(ambiente)
                .bind("signataria.opt-in.anuencias", Bindable.listOf(Evidencia.class),
                        new NoUnboundElementsBindHandler(BindHandler.DEFAULT))
                .orElseGet(List::of);
        var porChave = new HashMap<Chave, AnuenciaOptIn>();
        for (var item : evidencias) {
            var evidencia = item.anuencia();
            var chave = new Chave(evidencia.financiador(), evidencia.sacador(), evidencia.codigoAutorizacao());
            if (porChave.putIfAbsent(chave, evidencia) != null) {
                throw new IllegalArgumentException("Anuência local duplicada para as partes e o código de autorização");
            }
        }
        var catalogo = Map.copyOf(porChave);
        return (financiador, sacador, codigo) -> Optional.ofNullable(catalogo.get(new Chave(financiador, sacador, codigo)));
    }

    private record Chave(Financiador financiador, Sacador sacador, String codigoAutorizacao) { }

    private record ChaveImpedimento(Financiador financiador, String raiz) { }

    record FatoImpedimento(UUID financiadorId, String financiadorCnpj, String sacadorCnpjOrigem,
            Situacao situacao, String referencia, Instant validoDesde, Instant validoAte) {
        FatoImpedimento {
            if (situacao == null || referencia == null || referencia.isBlank()
                    || !microssegundoExato(validoDesde) || !microssegundoExato(validoAte) || !validoAte.isAfter(validoDesde)) {
                throw new IllegalArgumentException("Fato local de impedimento exige situação, referência e intervalo válido em microssegundos");
            }
        }

        private static boolean microssegundoExato(Instant instante) {
            return instante != null && instante.getNano() % 1_000 == 0;
        }

        boolean aplicavelEm(Instant instante) {
            return !instante.isBefore(validoDesde) && instante.isBefore(validoAte);
        }

        ChaveImpedimento chave() {
            return new ChaveImpedimento(new Financiador(financiadorId, new Cnpj(financiadorCnpj)),
                    new Cnpj(sacadorCnpjOrigem).valor().substring(0, 8));
        }

        FonteImpedimentoOptOut.Evidencia evidenciaEm(Instant instante) {
            var chave = chave();
            return new FonteImpedimentoOptOut.Evidencia(new ImpedimentoOptOut(chave.financiador(), chave.raiz(), instante, situacao),
                    "catalogo-local:" + referencia);
        }
    }

    record Evidencia(UUID financiadorId, String financiadorCnpj, UUID sacadorId, String sacadorCnpj, String codigoAutorizacao,
            LocalDate dataAutorizacao, Abrangencia abrangencia, Instant inicioVigencia, Instant fimVigencia) {
        AnuenciaOptIn anuencia() {
            if (abrangencia != Abrangencia.AGENDA_ATIVA) {
                throw new IllegalArgumentException("Anuência local exige abrangência de Agenda ativa");
            }
            return new AnuenciaOptIn(new Financiador(financiadorId, new Cnpj(financiadorCnpj)),
                    new Sacador(sacadorId, new Cnpj(sacadorCnpj)), codigoAutorizacao, dataAutorizacao,
                    new ParametrosOptIn(abrangencia, inicioVigencia.truncatedTo(ChronoUnit.MICROS),
                            fimVigencia.truncatedTo(ChronoUnit.MICROS)));
        }
    }
}
