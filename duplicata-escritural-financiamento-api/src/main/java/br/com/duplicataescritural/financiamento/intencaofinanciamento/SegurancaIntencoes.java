package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.io.IOException;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import br.com.duplicataescritural.financiamento.intencaofinanciamento.ServicoRegistroIntencao.Operador;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.server.Cookie;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.boot.web.server.servlet.Session;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
@Profile("local")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "financiamento.intencao", name = {"habilitada", "interface-habilitada"}, havingValue = "true")
class SegurancaIntencoes {
    static final String RAIZ = "/intencoes";
    static final String EMISSOR_LOCAL = "urn:banco-dup:operadores-locais";
    private static final String LOGIN = RAIZ + "/entrar";
    private static final String COOKIE = "DUPINTENCAO";
    private static final String LOOPBACK = "127.0.0.1";
    private static final String PERMISSAO = "REGISTRAR_INTENCAO";

    private final List<Conta> contas;
    private final Map<String, Operador> operadores;

    SegurancaIntencoes(Environment ambiente) {
        var filtraRequisicao = Binder.get(ambiente)
                .bind("spring.security.filter.dispatcher-types", Bindable.setOf(DispatcherType.class))
                .map(tipos -> tipos.contains(DispatcherType.REQUEST)).orElse(true);
        if (!LOOPBACK.equals(ambiente.getProperty("server.address"))
                || !ambiente.getProperty("server.ssl.enabled", Boolean.class, false)
                || !ambiente.getProperty("server.servlet.context-path", "").isEmpty()
                || !"/".equals(ambiente.getProperty("spring.mvc.servlet.path", "/"))
                || !"none".equalsIgnoreCase(ambiente.getProperty("server.forward-headers-strategy", "none"))
                || ambiente.containsProperty("management.server.port")
                || ambiente.containsProperty("management.server.address") || !filtraRequisicao) {
            throw new IllegalStateException("Interface de intenção exige HTTPS em 127.0.0.1, contexto raiz e acesso direto");
        }

        contas = Binder.get(ambiente).bind("financiamento.intencao.contas", Bindable.listOf(Conta.class)).orElse(List.of());
        var porUsuario = new HashMap<String, Operador>();
        var sujeitos = new HashSet<String>();
        for (var conta : contas) {
            var operador = new Operador(EMISSOR_LOCAL, conta.sujeito());
            if (porUsuario.putIfAbsent(conta.usuario(), operador) != null || !sujeitos.add(operador.sujeito())) {
                throw new IllegalStateException("Conta ou sujeito local duplicado");
            }
        }
        if (porUsuario.isEmpty()) {
            throw new IllegalStateException("Interface de intenção exige contas nominais provisionadas");
        }
        operadores = Map.copyOf(porUsuario);
    }

    Operador operador(String usuario) {
        return operadores.get(usuario);
    }

    @Bean
    WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> sessaoIntencoes() {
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
    @Order(3)
    SecurityFilterChain acessoIntencoes(HttpSecurity http) throws Exception {
        var usuarios = new InMemoryUserDetailsManager(contas.stream()
                .map(conta -> User.withUsername(conta.usuario()).password(conta.senhaHash()).authorities(PERMISSAO).build())
                .toList());
        var provider = new DaoAuthenticationProvider(usuarios);
        provider.setPasswordEncoder(new BCryptPasswordEncoder());
        return http.securityMatcher(RAIZ, RAIZ + "/**")
                .authenticationManager(new ProviderManager(provider))
                .httpBasic(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(sessao -> sessao.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(fixacao -> fixacao.changeSessionId()))
                .addFilterBefore(new SomenteHttpsLocal(), CsrfFilter.class)
                .formLogin(login -> login.loginPage(LOGIN).loginProcessingUrl(LOGIN)
                        .defaultSuccessUrl(RAIZ, true).failureUrl(LOGIN + "?erro"))
                .logout(saida -> saida.logoutUrl(RAIZ + "/sair").logoutSuccessUrl(LOGIN))
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'none'; style-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"))
                        .addHeaderWriter((requisicao, resposta) -> resposta.setHeader("Referrer-Policy", "same-origin")))
                .authorizeHttpRequests(acesso -> acesso
                        .requestMatchers(HttpMethod.GET, LOGIN, RAIZ + "/estilo.css").permitAll()
                        .requestMatchers(HttpMethod.POST, LOGIN).permitAll()
                        .requestMatchers(HttpMethod.GET, RAIZ, RAIZ + "/recuperar").hasAuthority(PERMISSAO)
                        .requestMatchers(HttpMethod.POST, RAIZ + "/preparar", RAIZ + "/confirmar",
                                RAIZ + "/cancelar", RAIZ + "/recuperar", RAIZ + "/sair").hasAuthority(PERMISSAO)
                        .anyRequest().denyAll())
                .build();
    }

    record Conta(String usuario, String sujeito, String senhaHash) {
        Conta {
            if (usuario == null || !usuario.matches("[A-Za-z0-9][A-Za-z0-9._-]{2,63}")
                    || senhaHash == null || !senhaHash.matches("\\$2[aby]\\$(1[0-4])\\$[./A-Za-z0-9]{53}")) {
                throw new IllegalArgumentException("Conta local exige usuário nominal e hash BCrypt com custo de 10 a 14");
            }
        }

        @Override public String toString() { return "Conta[credenciais omitidas]"; }
    }

    private static final class SomenteHttpsLocal extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
                throws ServletException, IOException {
            var origens = Collections.list(req.getHeaders("Origin"));
            var origemEsperada = "https://" + LOOPBACK + (req.getLocalPort() == 443 ? "" : ":" + req.getLocalPort());
            if (!req.isSecure() || !LOOPBACK.equals(req.getRemoteAddr()) || !LOOPBACK.equals(req.getServerName())
                    || req.getServerPort() != req.getLocalPort()
                    || req.getHeader("Forwarded") != null || req.getHeader("X-Forwarded-Host") != null
                    || req.getHeader("X-Forwarded-Proto") != null || req.getHeader("X-Forwarded-For") != null
                    || req.getHeader("X-Forwarded-Port") != null || req.getHeader("X-Forwarded-Prefix") != null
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
