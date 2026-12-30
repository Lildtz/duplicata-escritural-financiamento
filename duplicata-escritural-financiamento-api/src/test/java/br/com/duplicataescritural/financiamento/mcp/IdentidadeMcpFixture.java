package br.com.duplicataescritural.financiamento.mcp;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import static org.assertj.core.api.Assertions.assertThat;

public final class IdentidadeMcpFixture {
    public static final String EMISSOR = "https://emissor.example.test";
    private static final String SENHA_FIXTURE = "somente-teste";
    public final SSLContext tls;
    public final int porta;
    public final String origem;
    public final String recurso;
    public final String impressaoChaveTls;
    private final RSAPrivateKey chave;
    private final Map<String, Object> propriedades;

    public IdentidadeMcpFixture(Path diretorio) throws Exception {
        Files.createDirectories(diretorio);
        var chaves = diretorio.resolve("fixture.p12");
        var keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        var processo = new ProcessBuilder(keytool, "-genkeypair", "-alias", "fixture",
                "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=127.0.0.1", "-ext", "SAN=ip:127.0.0.1",
                "-storetype", "PKCS12", "-keystore", chaves.toString(), "-storepass", SENHA_FIXTURE, "-validity", "2")
                .redirectErrorStream(true).start();
        assertThat(processo.waitFor(15, TimeUnit.SECONDS)).isTrue();
        assertThat(processo.exitValue()).withFailMessage(() -> lerSaida(processo)).isZero();
        var senha = SENHA_FIXTURE.toCharArray();
        var deposito = KeyStore.getInstance(chaves.toFile(), senha);
        var certificado = deposito.getCertificate("fixture");
        impressaoChaveTls = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(certificado.getPublicKey().getEncoded()));
        chave = (RSAPrivateKey) deposito.getKey("fixture", senha);
        var publica = Files.writeString(diretorio.resolve("emissor.pem"), "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(certificado.getPublicKey().getEncoded())
                + "\n-----END PUBLIC KEY-----\n");

        var confianca = KeyStore.getInstance("PKCS12");
        confianca.load(null);
        confianca.setCertificateEntry("fixture", certificado);
        var gerenciador = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        gerenciador.init(confianca);
        tls = SSLContext.getInstance("TLS");
        tls.init(null, gerenciador.getTrustManagers(), null);
        try (var socket = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            porta = socket.getLocalPort();
        }
        origem = "https://127.0.0.1:" + porta;

        recurso = origem + ConfiguracaoMcp.ENDPOINT;
        propriedades = Map.of("server.port", porta, "server.address", "127.0.0.1",
                "server.ssl.enabled", true, "server.ssl.key-store", chaves.toUri().toString(),
                "server.ssl.key-store-password", SENHA_FIXTURE,
                "financiamento.mcp.habilitado", true, "financiamento.mcp.recurso", recurso,
                "financiamento.mcp.emissor", EMISSOR, "financiamento.mcp.chave-publica", publica.toUri().toString());
    }

    public Map<String, Object> propriedades() {
        return propriedades;
    }

    public String assinar(String emissor, String audiencia, Instant expira, String escopo, String sujeito) throws JOSEException {
        var claims = new JWTClaimsSet.Builder().issuer(emissor).subject(sujeito).audience(audiencia)
                .expirationTime(expira == null ? null : Date.from(expira)).claim("scope", escopo).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(chave));
        return jwt.serialize();
    }

    public String token(String sujeito) throws JOSEException {
        return assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ConfiguracaoMcp.ESCOPO, sujeito);
    }

    private static String lerSaida(Process processo) {
        try {
            return new String(processo.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return e.getMessage();
        }
    }
}
