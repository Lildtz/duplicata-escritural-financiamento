package br.com.duplicataescritural.signataria.registro.agenda.infraestrutura;

import br.com.duplicataescritural.signataria.PapelOperacional;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.ServicoProcessamentoAgenda;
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
@ConditionalOnProperty(prefix = "signataria.agenda.processamento", name = "habilitado", havingValue = "true")
public class AgendadorAgenda {
    private static final Logger LOG = LoggerFactory.getLogger(AgendadorAgenda.class);
    private final ServicoProcessamentoAgenda processamento;

    public AgendadorAgenda(ServicoProcessamentoAgenda processamento) {
        this.processamento = processamento;
    }

    @Scheduled(fixedDelayString = "${signataria.agenda.processamento.polling:1s}")
    public void processar() {
        try {
            processamento.processarProximo();
        } catch (RuntimeException falha) {
            LOG.warn("Não foi possível coordenar a Agenda; trabalho durável será reavaliado no próximo polling");
        }
    }
}
