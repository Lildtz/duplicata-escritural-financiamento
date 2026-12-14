package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka;

import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoProcessamentoEscrituracao;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka.ConfiguracaoKafkaEscrituracao.DLT;

class ConsumidorEscrituracao {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private final ServicoProcessamentoEscrituracao servico;
    private final TransporteEscrituracaoKafka transporte;
    private final MeterRegistry metricas;

    ConsumidorEscrituracao(ServicoProcessamentoEscrituracao servico, TransporteEscrituracaoKafka transporte,
            MeterRegistry metricas) {
        this.servico = servico;
        this.transporte = transporte;
        this.metricas = metricas;
    }

    void receber(ConsumerRecord<String, String> registro) {
        try {
            UUID id = interpretar(registro);
            if (id == null) {
                enviarDlt(registro, "MENSAGEM_INVALIDA_OU_INCOMPATIVEL");
            } else if (!servico.processarDisparo(id)) {
                enviarDlt(registro, "PROCESSAMENTO_AUSENTE");
            } else {
                medir("confirmavel");
            }
        } catch (RuntimeException falha) {
            medir("reentrega");
            // A exceção sanitizada mantém o offset pendente, sem dados da mensagem original.
            throw new IllegalStateException("Disparo de Escrituração sem confirmação durável");
        }
    }

    private UUID interpretar(ConsumerRecord<String, String> registro) {
        var valor = registro.value();
        if (valor == null || valor.length() > 512) return null;
        try {
            var dados = JSON.readTree(valor);
            if (dados == null || !dados.isObject() || dados.size() != 3
                    || !"ExecutarEscrituracao".equals(dados.path("tipo").asString(""))
                    || !dados.path("versao").isIntegralNumber() || !dados.path("versao").canConvertToInt()
                    || dados.path("versao").intValue() != 1) {
                return null;
            }
            var id = dados.path("idProcessamento").asString("");
            if (!id.equals(registro.key())) return null;
            UUID uuid = UUID.fromString(id);
            return uuid.toString().equals(id) ? uuid : null;
        } catch (JacksonException | IllegalArgumentException invalida) {
            return null;
        }
    }

    private void enviarDlt(ConsumerRecord<String, String> registro, String motivo) {
        var chave = registro.partition() + ":" + registro.offset();
        var diagnostico = """
                {"motivo":"%s","particao":%d,"offset":%d}
                """.formatted(motivo, registro.partition(), registro.offset()).strip();
        transporte.publicar(DLT, chave, diagnostico);
        medir("dlt");
    }

    private void medir(String resultado) {
        metricas.counter("signataria.escrituracao.kafka.consumo", "resultado", resultado).increment();
    }
}
