package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.kafka.core.KafkaTemplate;

class TransporteEscrituracaoKafka {
    private final KafkaTemplate<String, String> kafka;

    TransporteEscrituracaoKafka(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    void publicar(String topico, String chave, String valor) {
        try {
            kafka.send(topico, chave, valor).get(6, TimeUnit.SECONDS);
        } catch (InterruptedException interrompida) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Publicação Kafka interrompida");
        } catch (ExecutionException | TimeoutException | RuntimeException falha) {
            throw new IllegalStateException("Publicação Kafka sem confirmação");
        }
    }
}
