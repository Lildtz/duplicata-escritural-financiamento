package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka;

import java.time.Duration;
import java.util.Map;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConfiguracaoProcessamento;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
@Profile("local")
@ConditionalOnProperty(prefix = "signataria.escrituracao.kafka", name = "habilitado", havingValue = "true")
class ConfiguracaoKafkaEscrituracao {
    static final String TOPICO = "signataria.escrituracao.executar.v1";
    static final String DLT = TOPICO + ".dlt";
    static final String GRUPO = "signataria-escrituracao-v1";
    static final String PREFIXO = "${signataria.escrituracao.kafka.";

    @Bean
    OutboxEscrituracao outboxEscrituracao(JdbcClient jdbc, FonteTempoOperacional tempo,
            ConfiguracaoProcessamento processamento) {
        if (!processamento.habilitado()) {
            throw new IllegalStateException("O piloto Kafka exige a recuperação PostgreSQL da Escrituração ativa");
        }
        return new OutboxEscrituracao(jdbc, tempo);
    }

    @Bean
    DefaultKafkaProducerFactory<String, String> produtorEscrituracao(
            @Value(PREFIXO + "bootstrap-servers:localhost:9092}") String servidor) {
        return new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, servidor,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.MAX_BLOCK_MS_CONFIG, 2_000,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 3_000,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 5_000));
    }

    @Bean
    TransporteEscrituracaoKafka transporteEscrituracaoKafka(DefaultKafkaProducerFactory<String, String> produtor) {
        return new TransporteEscrituracaoKafka(new KafkaTemplate<>(produtor));
    }

    @Bean(defaultCandidate = false)
    ThreadPoolTaskScheduler agendadorOutbox() {
        var agendador = new ThreadPoolTaskScheduler();
        agendador.setThreadNamePrefix("outbox-escrituracao-");
        return agendador;
    }

    @Bean
    RelayEscrituracao relayEscrituracao(OutboxEscrituracao outbox, TransporteEscrituracaoKafka transporte,
            MeterRegistry metricas,
            @Value(PREFIXO + "lote:16}") int lote,
            @Value(PREFIXO + "retencao:7d}") Duration retencao) {
        return new RelayEscrituracao(outbox, transporte, metricas, lote, retencao);
    }

    @Bean
    ConsumidorEscrituracao consumidorEscrituracao(ServicoProcessamentoEscrituracao servico,
            TransporteEscrituracaoKafka transporte, MeterRegistry metricas) {
        return new ConsumidorEscrituracao(servico, transporte, metricas);
    }

    @Bean
    KafkaMessageListenerContainer<String, String> listenerEscrituracao(ConsumidorEscrituracao consumidor,
            @Value(PREFIXO + "bootstrap-servers:localhost:9092}") String servidor) {
        var factory = new DefaultKafkaConsumerFactory<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, servidor,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 1));
        var propriedades = new ContainerProperties(TOPICO);
        propriedades.setGroupId(GRUPO);
        propriedades.setAckMode(ContainerProperties.AckMode.RECORD);
        propriedades.setMessageListener((MessageListener<String, String>) consumidor::receber);
        var listener = new KafkaMessageListenerContainer<>(factory, propriedades);
        listener.setBeanName("listenerEscrituracao");
        var erro = new DefaultErrorHandler(new FixedBackOff(1_000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        erro.setClassifications(Map.of(), true);
        erro.setAckAfterHandle(false);
        listener.setCommonErrorHandler(erro);
        return listener;
    }
}
