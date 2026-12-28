package br.com.duplicataescritural.financiamento.mcp;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@Lazy(false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "financiamento.mcp", name = "habilitado", havingValue = "true")
public class ConfiguracaoMcp {
    public static final String ENDPOINT = "/mcp";
    public static final String METADADOS = "/.well-known/oauth-protected-resource" + ENDPOINT;
    static final String ESCOPO = "financiamento.simular_desconto";
    public static final String ESCOPO_PLANEJAMENTO = "financiamento.planejar_financiamento";
    private static final Map<String, String> AUTORIDADES_POR_FERRAMENTA = Map.of(
            SimularDescontoDuplicatasMcp.NOME, "SCOPE_" + ESCOPO,
            PlanejarFinanciamentoMcp.NOME, "SCOPE_" + ESCOPO_PLANEJAMENTO);
    private static final String AUTORIDADES = ConfiguracaoMcp.class.getName() + ".autoridades";
    private static final int MAX_BYTES = 16 * 1024;
    private static final int MAX_REQUISICOES = 2;
    private static final String ATRIBUTO_CADEIA = ConfiguracaoMcp.class.getName() + ".cadeia";
    private static final Object CADEIA_MCP = new Object();
    private static final String OBSERVACAO_HTTP = ConfiguracaoMcp.class.getName() + ".observacaoHttp";

    private final URI recurso;
    private final URI emissor;
    private final String origem;
    private final Path chavePublica;

    public ConfiguracaoMcp(Environment ambiente) {
        validarAmbiente(ambiente);
        recurso = uriHttps(ambiente, "financiamento.mcp.recurso");
        emissor = uriHttps(ambiente, "financiamento.mcp.emissor");
        int porta = recurso.getPort() == -1 ? 443 : recurso.getPort();
        if (!List.of("127.0.0.1", "localhost").contains(recurso.getHost())
                || !ENDPOINT.equals(recurso.getRawPath())
                || porta != ambiente.getProperty("server.port", Integer.class, 8080)) {
            throw new IllegalStateException("MCP exige URI de recurso HTTPS local com caminho /mcp e porta do servidor");
        }
        origem = porta == 443 ? "https://" + recurso.getHost() : "https://" + recurso.getRawAuthority();
        var chave = URI.create(ambiente.getRequiredProperty("financiamento.mcp.chave-publica"));
        if (!"file".equals(chave.getScheme()) || chave.isOpaque() || chave.getRawAuthority() != null
                || chave.getRawQuery() != null || chave.getRawFragment() != null) {
            throw new IllegalStateException("MCP exige chave pública RSA em arquivo local com URI file:");
        }
        chavePublica = Path.of(chave);
    }

    @Bean
    WebMvcStatelessServerTransport transporteMcp(ObservationRegistry observacoes) {
        return WebMvcStatelessServerTransport.builder()
                .messageEndpoint(ENDPOINT)
                .jsonMapper(new JacksonMcpJsonMapper(JsonMapper.builder()
                        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build()))
                .maxRequestSize(MAX_BYTES)
                .contextExtractor(requisicao -> {
                    var principal = requisicao.principal().orElse(null);
                    if (principal instanceof JwtAuthenticationToken autenticacao && autenticacao.isAuthenticated()) {
                        var jwt = autenticacao.getToken();
                        var chamador = new VinculosSimulacaoMcp.Chamador(jwt.getIssuer().toString(), jwt.getSubject());
                        var contexto = new HashMap<String, Object>();
                        contexto.put(VinculosSimulacaoMcp.CHAMADOR, chamador);
                        contexto.put(AUTORIDADES, autenticacao.getAuthorities().stream()
                                .map(GrantedAuthority::getAuthority).collect(Collectors.toUnmodifiableSet()));
                        try {
                            var observacao = observacoes.getCurrentObservation();
                            if (observacao != null) {
                                contexto.put(OBSERVACAO_HTTP, observacao);
                            }
                        } catch (RuntimeException | LinkageError falha) {
                            // A chamada segue com a identidade autenticada.
                        }
                        return McpTransportContext.create(Map.copyOf(contexto));
                    }
                    return McpTransportContext.EMPTY;
                })
                .build();
    }

    @Bean
    McpStatelessSyncServer servidorMcp(WebMvcStatelessServerTransport transporte, Environment ambiente,
            ServicoSimulacaoDescontoRde simulacao, ServicoPlanejamentoFinanciamento planejamento) {
        var vinculos = new VinculosSimulacaoMcp(ambiente, emissor.toString());
        var ferramentaSimulacao = new SimularDescontoDuplicatasMcp(simulacao, vinculos);
        var ferramentaPlanejamento = new PlanejarFinanciamentoMcp(planejamento, vinculos);
        return McpServer.sync(transporte).serverInfo("duplicata-escritural-financiamento-api", "0.0.1")
                // O adapter valida o schema para responder sem dados da requisição nas mensagens de erro.
                .validateToolInputs(false)
                .addToolFilter((contexto, ferramenta) -> temEscopo(contexto, ferramenta.name()))
                .toolCall(ferramentaSimulacao.contrato(), (contexto, pedido) ->
                        executarComEscopo(contexto, pedido, ferramentaSimulacao::executar))
                .toolCall(ferramentaPlanejamento.contrato(), (contexto, pedido) ->
                        executarComEscopo(contexto, pedido, ferramentaPlanejamento::executar))
                .build();
    }

    private static boolean temEscopo(McpTransportContext contexto, String ferramenta) {
        var autoridade = AUTORIDADES_POR_FERRAMENTA.get(ferramenta);
        return autoridade != null && contexto.get(AUTORIDADES) instanceof Set<?> autoridades
                && autoridades.contains(autoridade);
    }

    private static CallToolResult executarComEscopo(McpTransportContext contexto, CallToolRequest pedido,
            BiFunction<McpTransportContext, CallToolRequest, CallToolResult> executar) {
        if (!temEscopo(contexto, pedido.name())) {
            return RespostaFerramentaMcp.erro("ESCOPO_INSUFICIENTE", "Escopo insuficiente para esta ferramenta.");
        }
        var escopo = abrirEscopoHttp(contexto);
        try {
            return executar.apply(contexto, pedido);
        } finally {
            if (escopo != null) {
                try {
                    escopo.close();
                } catch (RuntimeException | LinkageError falha) {
                    // A telemetria preserva a resposta e a exceção originais.
                }
            }
        }
    }

    private static Observation.Scope abrirEscopoHttp(McpTransportContext contexto) {
        try {
            // O SDK pode executar a ferramenta em outra thread.
            if (contexto.get(OBSERVACAO_HTTP) instanceof Observation observacao) {
                return observacao.openScope();
            }
        } catch (RuntimeException | LinkageError falha) {
            // Uma falha de tracing preserva a execução da ferramenta.
        }
        return null;
    }

    @Bean
    @DependsOn("servidorMcp")
    RouterFunction<ServerResponse> rotasMcp(WebMvcStatelessServerTransport transporte) {
        var vagas = new Semaphore(MAX_REQUISICOES);
        return transporte.getRouterFunction().filter((requisicao, continuar) -> {
            // Uma rota alcançada fora da cadeia dedicada deve falhar fechada.
            if (requisicao.servletRequest().getAttribute(ATRIBUTO_CADEIA) != CADEIA_MCP) {
                return ServerResponse.notFound().build();
            }
            var versoes = requisicao.headers().header("MCP-Protocol-Version");
            if (!versoes.isEmpty() && (versoes.size() != 1 || !transporte.protocolVersions().contains(versoes.getFirst()))) {
                return ServerResponse.badRequest().build();
            }
            if (!HttpMethod.POST.equals(requisicao.method())) {
                return continuar.handle(requisicao);
            }
            if (!vagas.tryAcquire()) {
                return ServerResponse.status(HttpStatus.SERVICE_UNAVAILABLE).build();
            }
            try {
                return continuar.handle(requisicao);
            } finally {
                vagas.release();
            }
        });
    }

    @Bean
    @Order(2)
    SecurityFilterChain segurancaMcp(HttpSecurity http) throws Exception {
        var caminhos = PathPatternRequestMatcher.withDefaults();
        var metadados = caminhos.matcher(HttpMethod.GET, METADADOS);
        var decoder = decodificador();
        var desafio = "Bearer resource_metadata=\"" + origem + METADADOS + "\", scope=\"" + ESCOPO + "\"";
        AuthenticationEntryPoint autenticar = (requisicao, resposta, falha) -> {
            if (falha instanceof OAuth2AuthenticationException oauth
                    && "invalid_request".equals(oauth.getError().getErrorCode())) {
                resposta.setHeader(HttpHeaders.WWW_AUTHENTICATE, desafio + ", error=\"invalid_request\"");
                resposta.setStatus(HttpStatus.BAD_REQUEST.value());
                return;
            }
            resposta.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                    falha instanceof OAuth2AuthenticationException ? desafio + ", error=\"invalid_token\"" : desafio);
            resposta.setStatus(HttpStatus.UNAUTHORIZED.value());
        };
        return http.securityMatcher(new OrRequestMatcher(caminhos.matcher(ENDPOINT + "/**"),
                        caminhos.matcher(METADADOS)))
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // O filtro de metadados OAuth responde antes da autenticação Bearer.
                .addFilterBefore(validarOrigem(), LogoutFilter.class)
                .authorizeHttpRequests(acesso -> acesso
                        .requestMatchers(metadados).permitAll()
                        .requestMatchers(caminhos.matcher(HttpMethod.GET, ENDPOINT),
                                caminhos.matcher(HttpMethod.POST, ENDPOINT))
                        .hasAnyAuthority("SCOPE_" + ESCOPO, "SCOPE_" + ESCOPO_PLANEJAMENTO)
                        .anyRequest().denyAll())
                .exceptionHandling(erros -> erros.authenticationEntryPoint(autenticar)
                        .accessDeniedHandler((requisicao, resposta, falha) -> {
                            resposta.setHeader(HttpHeaders.WWW_AUTHENTICATE, desafio + ", error=\"insufficient_scope\"");
                            resposta.setStatus(HttpStatus.FORBIDDEN.value());
                        }))
                .oauth2ResourceServer(oauth -> oauth
                        .authenticationEntryPoint(autenticar)
                        .protectedResourceMetadata(prm -> prm.protectedResourceMetadataCustomizer(documento -> documento
                                .resource(recurso.toString()).authorizationServer(emissor.toString())
                                .scope(ESCOPO).scope(ESCOPO_PLANEJAMENTO).bearerMethod("header")))
                        .jwt(jwt -> jwt.decoder(decoder)))
                .build();
    }

    private Filter validarOrigem() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest requisicao, HttpServletResponse resposta,
                    FilterChain cadeia) throws ServletException, IOException {
                var origens = Collections.list(requisicao.getHeaders(HttpHeaders.ORIGIN));
                if (!requisicao.isSecure() || !"127.0.0.1".equals(requisicao.getLocalAddr())
                        || (!origens.isEmpty() && !origens.equals(List.of(origem)))) {
                    resposta.setStatus(HttpStatus.FORBIDDEN.value());
                    return;
                }
                requisicao.setAttribute(ATRIBUTO_CADEIA, CADEIA_MCP);
                try {
                    cadeia.doFilter(requisicao, resposta);
                } finally {
                    requisicao.removeAttribute(ATRIBUTO_CADEIA);
                }
            }
        };
    }

    private JwtDecoder decodificador() throws IOException {
        NimbusJwtDecoder decoder;
        try (var entrada = Files.newInputStream(chavePublica)) {
            decoder = NimbusJwtDecoder.withPublicKey(RsaKeyConverters.x509().convert(entrada))
                    .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        }
        var erro = new OAuth2Error("invalid_token");
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(emissor.toString()),
                token -> token.getExpiresAt() != null && token.getSubject() != null && !token.getSubject().isBlank()
                        && token.getAudience() != null && token.getAudience().contains(recurso.toString())
                        ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(erro)));
        return decoder;
    }

    private static URI uriHttps(Environment ambiente, String propriedade) {
        var uri = URI.create(ambiente.getRequiredProperty(propriedade));
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getPort() == 0 || uri.getPort() > 65535
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalStateException(propriedade + " exige URI HTTPS com host e porta válidos, sem credenciais, query ou fragmento");
        }
        return uri;
    }

    private static void validarAmbiente(Environment ambiente) {
        if (!ambiente.acceptsProfiles(Profiles.of("local"))
                || !"127.0.0.1".equals(ambiente.getProperty("server.address"))
                || !"true".equalsIgnoreCase(ambiente.getProperty("server.ssl.enabled"))) {
            throw new IllegalStateException("MCP exige perfil local, bind em 127.0.0.1 e HTTPS");
        }
        if (!ambiente.getProperty("server.servlet.context-path", "").isEmpty()
                || !"/".equals(ambiente.getProperty("spring.mvc.servlet.path", "/"))
                || !"none".equalsIgnoreCase(ambiente.getProperty("server.forward-headers-strategy", "none"))
                || ambiente.containsProperty("management.server.port")
                || ambiente.containsProperty("management.server.address")) {
            throw new IllegalStateException("MCP exige caminhos no contexto raiz, sem headers encaminhados ou servidor de gerenciamento separado");
        }
        var filtraRequisicao = Binder.get(ambiente)
                .bind("spring.security.filter.dispatcher-types", Bindable.setOf(DispatcherType.class))
                .map(tipos -> tipos.contains(DispatcherType.REQUEST)).orElse(true);
        if (!filtraRequisicao) {
            throw new IllegalStateException("MCP exige filtro de segurança para dispatch REQUEST");
        }
    }
}
