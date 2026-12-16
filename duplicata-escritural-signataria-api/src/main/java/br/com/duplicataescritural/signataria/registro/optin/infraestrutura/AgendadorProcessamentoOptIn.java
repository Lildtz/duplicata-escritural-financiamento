package br.com.duplicataescritural.signataria.registro.optin.infraestrutura;

import br.com.duplicataescritural.signataria.PapelOperacional;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoProcessamentoOptIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@Conditional(PapelOperacional.ComWorker.class)
@Profile("local")
@EnableScheduling
@ConditionalOnProperty(prefix = "signataria.opt-in.processamento", name = "habilitado", havingValue = "true")
public class AgendadorProcessamentoOptIn {
    private static final Logger LOG = LoggerFactory.getLogger(AgendadorProcessamentoOptIn.class);
    private final ServicoProcessamentoOptIn servico;

    public AgendadorProcessamentoOptIn(ServicoProcessamentoOptIn servico) {
        this.servico = servico;
    }

    @Scheduled(fixedDelayString = "${signataria.opt-in.processamento.polling:1s}")
    public void processar() {
        try {
            servico.processarProximo();
        } catch (RuntimeException falha) {
            LOG.warn("Não foi possível coordenar o processamento de Opt-in. O polling reavaliará o trabalho durável");
        }
    }
}
