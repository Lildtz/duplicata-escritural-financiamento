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
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.PoliticaProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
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
public class ConfiguracaoInformeOptIn {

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
