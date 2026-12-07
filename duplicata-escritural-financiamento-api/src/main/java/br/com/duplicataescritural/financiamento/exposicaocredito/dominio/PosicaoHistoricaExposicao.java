package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.ReferenciaDuplicata;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;

public record PosicaoHistoricaExposicao(ReferenciaPosicao referencia, CompletudeDeclarada completudeDeclarada,
        Optional<ManifestoCobertura> manifesto, List<OperacaoRecebida> operacoesRecebidas) {

    public PosicaoHistoricaExposicao {
        Objects.requireNonNull(referencia);
        Objects.requireNonNull(completudeDeclarada);
        Objects.requireNonNull(manifesto);
        operacoesRecebidas = List.copyOf(operacoesRecebidas);
    }

    public enum CompletudeDeclarada { COMPLETA, PARCIAL, DESCONHECIDA }

    public record ReferenciaPosicao(Escopo escopo, String origem, String versao) {
        public ReferenciaPosicao {
            Objects.requireNonNull(escopo);
            if (origem == null || origem.isBlank() || versao == null || versao.isBlank()) {
                throw new IllegalArgumentException("Origem e versão da posição obrigatórias");
            }
        }
    }

    /** Um mapa externo vazio declara a ausência de operações no recorte. */
    public record ManifestoCobertura(ReferenciaPosicao referencia, Map<UUID, Map<UUID, VinculoAlocacao>> operacoes) {
        public ManifestoCobertura {
            Objects.requireNonNull(referencia);
            var copia = new HashMap<UUID, Map<UUID, VinculoAlocacao>>();
            operacoes.forEach((id, alocacoes) -> copia.put(id, Map.copyOf(alocacoes)));
            operacoes = Map.copyOf(copia);
        }
    }

    public record VinculoAlocacao(ReferenciaDuplicata duplicata, String cnpjSacado) {
        public VinculoAlocacao {
            Objects.requireNonNull(duplicata);
            Objects.requireNonNull(cnpjSacado);
        }
    }

    /** Os totais declarados abrangem a operação inteira, inclusive alocações omitidas na entrega. */
    public record OperacaoRecebida(UUID idOperacao, BigDecimal principalContratado, BigDecimal saldoDevedorPrincipal,
            List<AlocacaoPrincipal> alocacoes) {
        public OperacaoRecebida {
            Objects.requireNonNull(idOperacao);
            alocacoes = List.copyOf(alocacoes);
        }
    }
}
