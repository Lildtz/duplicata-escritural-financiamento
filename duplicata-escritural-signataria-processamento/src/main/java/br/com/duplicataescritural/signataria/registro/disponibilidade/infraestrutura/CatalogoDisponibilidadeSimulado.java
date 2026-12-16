package br.com.duplicataescritural.signataria.registro.disponibilidade.infraestrutura;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;

public final class CatalogoDisponibilidadeSimulado {
    private final Fonte fonte;
    private final Map<ReferenciaDuplicata, EvidenciaDisponibilidade> evidencias;
    private final Map<ReferenciaDuplicata, EvidenciaFinanceira> financeiras;

    CatalogoDisponibilidadeSimulado(Fonte fonte, Collection<EvidenciaDisponibilidade> evidencias) {
        this(fonte, evidencias, Map.of());
    }

    CatalogoDisponibilidadeSimulado(Fonte fonte, Collection<EvidenciaDisponibilidade> evidencias,
            Map<ReferenciaDuplicata, EvidenciaFinanceira> financeiras) {
        this.fonte = Objects.requireNonNull(fonte);
        var indice = new HashMap<ReferenciaDuplicata, EvidenciaDisponibilidade>();
        for (var evidencia : evidencias) {
            if (!fonte.equals(evidencia.fonte())
                    || !fonte.origemEscrituracao().equals(evidencia.duplicata().origemEscrituracao())) {
                throw new IllegalArgumentException("Evidência incompatível com a fonte do catálogo");
            }
            if (indice.putIfAbsent(evidencia.duplicata(), evidencia) != null) {
                throw new IllegalArgumentException("Identidade de duplicata duplicada no catálogo");
            }
        }
        this.evidencias = Map.copyOf(indice);
        this.financeiras = Map.copyOf(financeiras);
    }

    public Fonte fonte() {
        return fonte;
    }

    public Optional<EvidenciaDisponibilidade> buscar(ReferenciaDuplicata duplicata) {
        return Optional.ofNullable(evidencias.get(Objects.requireNonNull(duplicata)));
    }

    public Optional<EvidenciaFinanceira> buscarFinanceira(ReferenciaDuplicata duplicata) {
        return Optional.ofNullable(financeiras.get(Objects.requireNonNull(duplicata)));
    }
}
