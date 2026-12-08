package br.com.duplicataescritural.signataria.seguranca;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FiltroTokenLocalTests {

    private static final String DETALHE_INTERNO = "SELECT segredo FROM tabela_interna";
    private static final String PREFIXO = "signataria.autenticacao-local";

    @ParameterizedTest
    @ValueSource(strings = {"11.222.333/0001-81", "12.abc.345/01de-35"})
    void vinculaDocumentoCanonicoApenasAoFinanciadorDoTokenCorrespondente(String cnpj) throws Exception {
        UUID financiador = UUID.randomUUID();
        UUID outro = UUID.randomUUID();
        String token = "A".repeat(43);
        String tokenLegado = "B".repeat(43);
        var propriedades = new MapConfigurationPropertySource(Map.of(
                PREFIXO + ".tokens[0].sha256", sha256(token),
                PREFIXO + ".tokens[0].financiador-id", financiador.toString(),
                PREFIXO + ".tokens[0].financiador-cnpj", cnpj,
                PREFIXO + ".tokens[1].sha256", sha256(tokenLegado),
                PREFIXO + ".tokens[1].financiador-id", outro.toString()));
        var configuracao = new Binder(propriedades).bind(PREFIXO, Bindable.of(TokensLocais.class)).get();
        var filtro = new FiltroTokenLocal(configuracao, mock(SacadorRepository.class));

        assertThat(autenticar(filtro, token)).isEqualTo(new FinanciadorAutenticado(financiador, Optional.of(new Cnpj(cnpj))));
        assertThat(autenticar(filtro, tokenLegado)).isEqualTo(new FinanciadorAutenticado(outro));
    }

    @Test
    void identidadeDoSacadorVemDoCadastroCorrespondenteAoToken() throws Exception {
        String token = "C".repeat(43);
        var sacador = new Sacador(UUID.randomUUID(), new Cnpj("12.abc.345/01de-35"), "Sacador de teste",
                ExemploEscrituracao.endereco(), LocalDate.of(2020, 1, 1), true);
        var sacadores = mock(SacadorRepository.class);
        when(sacadores.findById(sacador.id())).thenReturn(Optional.of(sacador));
        var filtro = new FiltroTokenLocal(
                new TokensLocais(List.of(new TokensLocais.Credencial(sha256(token), sacador.id()))), sacadores);

        assertThat(autenticar(filtro, token)).isEqualTo(new SacadorAutenticado(sacador.fotografia()));
    }

    private static Object autenticar(FiltroTokenLocal filtro, String token) throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        request.addHeader("X-CNPJ", "11222333000262");
        var response = new MockHttpServletResponse();
        var principal = new AtomicReference<>();
        filtro.doFilterInternal(request, response, (req, res) ->
                principal.set(SecurityContextHolder.getContext().getAuthentication().getPrincipal()));
        assertThat(response.getStatus()).isEqualTo(200);
        return principal.get();
    }

    private static String sha256(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII)));
    }

    @ParameterizedTest
    @MethodSource("falhasPersistencia")
    void classificaFalhaDoCadastroSemExporTokenOuDetalhes(DataAccessException falha, int esperado) throws Exception {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII)));
        UUID id = UUID.randomUUID();
        var configuracao = new TokensLocais(List.of(new TokensLocais.Credencial(sha256, id)));
        var sacadores = mock(SacadorRepository.class);
        when(sacadores.findById(id)).thenThrow(falha);
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        new FiltroTokenLocal(configuracao, sacadores).doFilterInternal(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(esperado);
        assertThat(response.getContentAsString()).doesNotContain(token, sha256, DETALHE_INTERNO);
        assertThat(chain.getRequest()).isNull();
    }

    static Stream<Arguments> falhasPersistencia() {
        return Stream.of(
                Arguments.of(new TransientDataAccessResourceException(DETALHE_INTERNO), 503),
                Arguments.of(new RecoverableDataAccessException(DETALHE_INTERNO), 503),
                Arguments.of(new DataIntegrityViolationException(DETALHE_INTERNO), 500),
                Arguments.of(new InvalidDataAccessApiUsageException(DETALHE_INTERNO), 500));
    }
}
