package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.net.ssl.SSLContext;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.Cookie;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.boot.web.server.servlet.Session;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.HttpSessionMutexListener;

@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
class AgenteWeb {
    static final String RAIZ = "/conversa";
    private static final String LOGIN = RAIZ + "/entrar";
    private static final String LOOPBACK = "127.0.0.1";
    private static final String COOKIE = "DUPCONVERSA";

    static SpringApplicationBuilder aplicacao() {
        return new SpringApplicationBuilder(AgenteWeb.class).web(WebApplicationType.SERVLET)
                .properties(Map.of("spring.config.name", "agente-financiamento",
                        "server.address", LOOPBACK, "server.port", 8443, "server.ssl.enabled", true,
                        "server.error.whitelabel.enabled", false, "server.servlet.encoding.force", true));
    }

    static void iniciar(String[] args) {
        if (args.length != 0) {
            throw new IllegalArgumentException("Use --web como único argumento. Configure a interface pelo ambiente.");
        }
        aplicacao().run();
    }

    AgenteWeb(Environment ambiente) {
        if (!LOOPBACK.equals(ambiente.getProperty("server.address"))
                || !ambiente.getProperty("server.ssl.enabled", Boolean.class, false)
                || !ambiente.getProperty("server.servlet.context-path", "").isEmpty()
                || !"/".equals(ambiente.getProperty("spring.mvc.servlet.path", "/"))
                || !"none".equalsIgnoreCase(ambiente.getProperty("server.forward-headers-strategy", "none"))
                || ambiente.containsProperty("management.server.port")
                || ambiente.containsProperty("spring.security.filter.dispatcher-types")) {
            throw new IllegalStateException("A conversa exige HTTPS em 127.0.0.1, contexto raiz e acesso direto.");
        }
    }

    @Bean
    WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> sessaoConversa() {
        return servidor -> {
            var sessao = new Session();
            sessao.setTimeout(Duration.ofMinutes(15));
            sessao.setTrackingModes(Set.of(Session.SessionTrackingMode.COOKIE));
            var cookie = sessao.getCookie();
            cookie.setName(COOKIE);
            cookie.setPath(RAIZ);
            cookie.setSecure(true);
            cookie.setHttpOnly(true);
            cookie.setSameSite(Cookie.SameSite.STRICT);
            servidor.setSession(sessao);
        };
    }

    @Bean
    ServletListenerRegistrationBean<HttpSessionMutexListener> mutexConversa() {
        return new ServletListenerRegistrationBean<>(new HttpSessionMutexListener());
    }

    @Bean
    BCryptPasswordEncoder senhaConversa() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    InMemoryUserDetailsManager operadorConversa(Environment ambiente) {
        var usuario = ambiente.getProperty("AGENTE_WEB_USUARIO", "");
        var hash = ambiente.getProperty("AGENTE_WEB_SENHA_HASH", "");
        if (!usuario.matches("[A-Za-z0-9][A-Za-z0-9._-]{2,63}")
                || !hash.matches("\\$2[aby]\\$(1[0-4])\\$[./A-Za-z0-9]{53}")) {
            throw new IllegalStateException("Provisione um operador local do Agente com hash BCrypt.");
        }
        return new InMemoryUserDetailsManager(User.withUsername(usuario).password(hash)
                .authorities("USAR_CONVERSA").build());
    }

    @Bean
    MetricasInferencia metricasConversa(Environment ambiente) {
        return MetricasInferencia.iniciar(() -> ambiente.getProperty(MetricasInferencia.DIRETORIO));
    }

    @Bean
    PaginaConversa paginaConversa(Environment ambiente, ObjectProvider<Modelo> fixture, MetricasInferencia metricas)
            throws Exception {
        var token = ambiente.getProperty("AGENTE_WEB_MCP_ACCESS_TOKEN", "");
        if (token.isBlank()) {
            throw new IllegalStateException("Provisione a credencial MCP de leitura do Agente web.");
        }
        URI recurso;
        try {
            recurso = URI.create(ambiente.getRequiredProperty("agente.mcp.recurso"));
            ClienteMcpFinanciamento.validarRecurso(recurso);
        } catch (IllegalArgumentException falha) {
            throw new IllegalStateException("Configure o recurso HTTPS local /mcp.");
        }
        var portaMcp = recurso.getPort() < 0 ? 443 : recurso.getPort();
        if (ambiente.getRequiredProperty("server.port", Integer.class) == portaMcp) {
            throw new IllegalStateException("A interface e o MCP exigem portas distintas.");
        }
        var modelo = fixture.getIfAvailable(() -> {
            if (MetricasInferencia.emCi()) {
                throw new IllegalStateException("A interface em CI exige um modelo simulado.");
            }
            return new Modelo(ConfiguracaoOllama.modeloLocal(metricas), false, null);
        });
        var tls = modelo.tlsMcp() == null ? SSLContext.getDefault() : modelo.tlsMcp();
        return new PaginaConversa(new JornadaSimulacao(modelo.chat(), System::nanoTime, metricas),
                recurso, token, tls, modelo.simulado());
    }

    @Bean
    SecurityFilterChain acessoConversa(HttpSecurity http) throws Exception {
        return http.httpBasic(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(sessao -> sessao.sessionFixation(fixacao -> fixacao.changeSessionId()))
                .addFilterBefore(new SomenteHttpsLocal(), CsrfFilter.class)
                .formLogin(login -> login.loginPage(LOGIN).loginProcessingUrl(LOGIN)
                        .defaultSuccessUrl(RAIZ, true).failureUrl(LOGIN + "?erro"))
                .logout(saida -> saida.logoutUrl(RAIZ + "/sair").logoutSuccessUrl(LOGIN)
                        .addLogoutHandler((req, resp, autenticacao) -> resp.addHeader("Set-Cookie",
                                ResponseCookie.from(COOKIE, "").path(RAIZ).secure(true).httpOnly(true)
                                        .sameSite("Strict").maxAge(Duration.ZERO).build().toString())))
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'none'; style-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"))
                        .addHeaderWriter((req, resp) -> resp.setHeader("Referrer-Policy", "same-origin")))
                .authorizeHttpRequests(acesso -> acesso
                        .requestMatchers(HttpMethod.GET, LOGIN, RAIZ + "/estilo.css").permitAll()
                        .requestMatchers(HttpMethod.POST, LOGIN).permitAll()
                        .requestMatchers(HttpMethod.GET, RAIZ).hasAuthority("USAR_CONVERSA")
                        .requestMatchers(HttpMethod.POST, RAIZ + "/propor", RAIZ + "/confirmar", RAIZ + "/cancelar",
                                RAIZ + "/retomar", RAIZ + "/limpar")
                        .hasAuthority("USAR_CONVERSA")
                        .anyRequest().denyAll())
                .build();
    }

    record Modelo(ChatModel chat, boolean simulado, SSLContext tlsMcp) { }

    private static final class SomenteHttpsLocal extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
                throws IOException, ServletException {
            var origens = Collections.list(req.getHeaders("Origin"));
            var origemEsperada = "https://" + LOOPBACK + (req.getLocalPort() == 443 ? "" : ":" + req.getLocalPort());
            var encaminhado = Collections.list(req.getHeaderNames()).stream().anyMatch(nome ->
                    nome.equalsIgnoreCase("Forwarded") || nome.regionMatches(true, 0, "X-Forwarded-", 0, 12));
            if (!req.isSecure() || !LOOPBACK.equals(req.getRemoteAddr()) || !LOOPBACK.equals(req.getServerName())
                    || req.getServerPort() != req.getLocalPort() || encaminhado || req.getHeader("Authorization") != null
                    || !origens.isEmpty() && !origens.equals(List.of(origemEsperada))) {
                resp.setStatus(403);
                return;
            }
            if ("POST".equals(req.getMethod())) {
                if (req.getContentLengthLong() < 0 || req.getContentLengthLong() > 16 * 1024) {
                    resp.setStatus(413);
                    return;
                }
                var tipo = req.getContentType();
                if (req.getQueryString() != null || tipo == null
                        || !MediaType.APPLICATION_FORM_URLENCODED_VALUE.equalsIgnoreCase(tipo.split(";", 2)[0].trim())) {
                    resp.setStatus(400);
                    return;
                }
            }
            chain.doFilter(req, resp);
        }
    }
}
