package br.com.duplicataescritural.signataria.seguranca;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class TokensLocaisTests {

    @Test
    void rejeitaDocumentoInvalidoOuInformadoParaPapelIncompativel() {
        var id = UUID.randomUUID();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TokensLocais.Credencial("a".repeat(64), null, id, "11222333000180"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TokensLocais.Credencial("a".repeat(64), null, id, " "));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TokensLocais.Credencial("a".repeat(64), id, null, "11222333000181"));
    }

    @Test
    void rejeitaVinculosAmbiguosNosDoisSentidosMesmoComFormatosDiferentes() {
        var id = UUID.randomUUID();
        var outroId = UUID.randomUUID();
        var primeira = new TokensLocais.Credencial("a".repeat(64), null, id, "12.abc.345/01de-35");
        var outroDocumento = new TokensLocais.Credencial("b".repeat(64), null, id, "11222333000181");
        var outroIdMesmoDocumento = new TokensLocais.Credencial("c".repeat(64), null, outroId, "12ABC34501DE35");
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais(List.of(primeira, outroDocumento)));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais(List.of(primeira, outroIdMesmoDocumento)));
    }

    @Test
    void permiteMaisDeUmTokenComMesmoVinculoSemInferirCnpjDaCredencialLegada() {
        var id = UUID.randomUUID();
        var primeira = new TokensLocais.Credencial("a".repeat(64), null, id, "12.abc.345/01de-35");
        var segunda = new TokensLocais.Credencial("b".repeat(64), null, id, "12ABC34501DE35");
        var legada = new TokensLocais.Credencial("c".repeat(64), null, id);
        var tokens = new TokensLocais(List.of(primeira, segunda, legada)).tokens();
        assertThat(tokens.get(0).autenticarFinanciador()).isEqualTo(tokens.get(1).autenticarFinanciador());
        assertThat(tokens.get(2).autenticarFinanciador().documento()).isEmpty();
    }

    @Test
    void exigeUmUnicoPapelPorCredencial() {
        UUID id = UUID.randomUUID();
        new TokensLocais(List.of(new TokensLocais.Credencial("a".repeat(64), null, id)));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais.Credencial("a".repeat(64), id, id));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais.Credencial("a".repeat(64), null, null));
    }

    @Test
    void naoAceitaConfiguracaoAusenteOuVazia() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais(List.of()));
    }

    @Test
    void naoAceitaTokenEmClaroNemDigestInvalido() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais.Credencial("nao-e-sha256", UUID.randomUUID()));
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais.Credencial("a".repeat(64), null));
    }

    @Test
    void naoPermiteAssociacaoAmbigua() {
        var primeira = new TokensLocais.Credencial("a".repeat(64), UUID.randomUUID());
        var segunda = new TokensLocais.Credencial("a".repeat(64), UUID.randomUUID());
        assertThatIllegalArgumentException().isThrownBy(() -> new TokensLocais(List.of(primeira, segunda)));
    }

    @Test
    void perfilLocalSemCredenciaisImpedeInicializacao() {
        var ambiente = new StandardEnvironment();
        ambiente.setActiveProfiles("local");
        assertThatIllegalStateException().isThrownBy(() -> new SegurancaEscrituracao().seguranca(null, ambiente, null));
    }
}
