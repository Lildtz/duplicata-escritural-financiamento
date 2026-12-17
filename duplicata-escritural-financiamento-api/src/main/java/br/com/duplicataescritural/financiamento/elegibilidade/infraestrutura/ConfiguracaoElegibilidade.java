package br.com.duplicataescritural.financiamento.elegibilidade.infraestrutura;

import java.time.Clock;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoElegibilidadeRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class ConfiguracaoElegibilidade {
    @Bean
    Clock relogioElegibilidade() {
        return Clock.systemUTC();
    }

    @Bean
    MotorElegibilidade motorElegibilidade() {
        return new MotorElegibilidade();
    }

    @Bean
    ServicoElegibilidade servicoElegibilidade(ServicoConsultaRecebiveis consultas, MotorElegibilidade motor, Clock relogio) {
        return new ServicoElegibilidade(consultas, motor, relogio);
    }

    @Bean
    ServicoElegibilidadeRde servicoElegibilidadeRde(ServicoJornadaRde jornada, MotorElegibilidade motor) {
        return new ServicoElegibilidadeRde(jornada, motor);
    }

    @Bean
    ServicoSelecaoNominalRde servicoSelecaoNominalRde(ServicoJornadaRde jornada, MotorElegibilidade motor) {
        return new ServicoSelecaoNominalRde(jornada, motor, new AnalisadorConcentracaoSacado());
    }
}
