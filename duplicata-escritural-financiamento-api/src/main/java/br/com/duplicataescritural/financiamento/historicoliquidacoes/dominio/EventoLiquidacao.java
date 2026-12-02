package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao.Referencia;

public interface EventoLiquidacao {
    Movimento movimento();

    record Chave(String origem, String idEvento) {
        public Chave {
            ObrigacaoLiquidacao.validarIdentificador(origem, "Origem do evento");
            ObrigacaoLiquidacao.validarIdentificador(idEvento, "ID do evento");
        }
    }

    /** A sequência é atribuída pela origem do evento e pode ser omitida para um único movimento visível na data. */
    record Movimento(Chave chave, Referencia obrigacao, BigDecimal valorPrincipal, LocalDate dataEfetiva,
            Instant registradoNaOrigemEm, Long sequencia) {
        public Movimento {
            Objects.requireNonNull(chave, "Chave do evento obrigatória");
            Objects.requireNonNull(obrigacao, "Referência da obrigação obrigatória");
            valorPrincipal = ObrigacaoLiquidacao.principalEmCentavos(valorPrincipal);
            Objects.requireNonNull(dataEfetiva, "Data efetiva obrigatória");
            Objects.requireNonNull(registradoNaOrigemEm, "Instante de registro na origem obrigatório");
        }
    }

    record Liquidacao(Movimento movimento) implements EventoLiquidacao {
        public Liquidacao {
            Objects.requireNonNull(movimento, "Movimento da liquidação obrigatório");
        }
    }

    record Estorno(Movimento movimento, Chave liquidacaoOriginal) implements EventoLiquidacao {
        public Estorno {
            Objects.requireNonNull(movimento, "Movimento do estorno obrigatório");
            Objects.requireNonNull(liquidacaoOriginal, "Referência à liquidação original obrigatória");
        }
    }
}
