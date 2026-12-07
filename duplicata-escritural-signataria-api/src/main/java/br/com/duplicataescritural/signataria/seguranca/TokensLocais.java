package br.com.duplicataescritural.signataria.seguranca;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

public record TokensLocais(List<Credencial> tokens) {

    public TokensLocais {
        if (tokens == null || tokens.isEmpty()) {
            throw new IllegalArgumentException("Perfil local exige configuração explícita de tokens SHA-256");
        }
        tokens = List.copyOf(tokens);
        var impressoes = new HashSet<String>();
        var documentosPorId = new HashMap<UUID, String>();
        var idsPorDocumento = new HashMap<String, UUID>();
        for (var token : tokens) {
            if (!impressoes.add(token.sha256())) {
                throw new IllegalArgumentException("Impressão de token duplicada");
            }
            if (token.financiadorCnpj() != null) {
                var id = token.financiadorId();
                var cnpj = token.financiadorCnpj();
                var documentoAnterior = documentosPorId.putIfAbsent(id, cnpj);
                var idAnterior = idsPorDocumento.putIfAbsent(cnpj, id);
                if ((documentoAnterior != null && !documentoAnterior.equals(cnpj))
                        || (idAnterior != null && !idAnterior.equals(id))) {
                    throw new IllegalArgumentException("Vínculo ambíguo entre UUID e CNPJ do Financiador");
                }
            }
        }
    }

    public record Credencial(String sha256, UUID sacadorId, UUID financiadorId, String financiadorCnpj) {
        public Credencial(String sha256, UUID sacadorId) {
            this(sha256, sacadorId, null);
        }

        public Credencial(String sha256, UUID sacadorId, UUID financiadorId) {
            this(sha256, sacadorId, financiadorId, null);
        }

        @ConstructorBinding
        public Credencial {
            if (sha256 == null || !sha256.matches("[0-9a-f]{64}") || (sacadorId == null) == (financiadorId == null)) {
                throw new IllegalArgumentException("Credencial local exige SHA-256 e exatamente uma identidade: Sacador ou Financiador");
            }
            if (financiadorCnpj != null) {
                if (financiadorId == null) {
                    throw new IllegalArgumentException("CNPJ de Financiador exige uma credencial de Financiador");
                }
                financiadorCnpj = new Cnpj(financiadorCnpj).valor();
            }
        }

        FinanciadorAutenticado autenticarFinanciador() {
            return new FinanciadorAutenticado(financiadorId, Optional.ofNullable(financiadorCnpj).map(Cnpj::new));
        }
    }
}
