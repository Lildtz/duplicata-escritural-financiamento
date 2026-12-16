package br.com.duplicataescritural.worker.observabilidade;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SegurancaWorker {
    SegurancaWorker(Environment ambiente) {
        if (!"127.0.0.1".equals(ambiente.getProperty("server.address"))
                || ambiente.containsProperty("management.server.port")
                || ambiente.containsProperty("management.server.address")) {
            throw new IllegalArgumentException("Worker exige Actuator no próprio servidor de loopback");
        }
        if (!"never".equals(ambiente.getProperty("management.endpoint.health.show-details"))
                || !"never".equals(ambiente.getProperty("management.endpoint.health.show-components"))
                || !"never".equals(ambiente.getProperty("management.endpoint.health.group.liveness.show-details", "never"))
                || !"never".equals(ambiente.getProperty("management.endpoint.health.group.readiness.show-details", "never"))
                || !"never".equals(ambiente.getProperty("management.endpoint.health.group.liveness.show-components", "never"))
                || !"never".equals(ambiente.getProperty("management.endpoint.health.group.readiness.show-components", "never"))) {
            throw new IllegalArgumentException("Worker expõe saúde sem detalhes de dependências");
        }
    }

    @Bean
    SecurityFilterChain segurancaOperacional(HttpSecurity http) throws Exception {
        return http.httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health",
                                "/actuator/health/readiness", "/actuator/health/liveness").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    UserDetailsService semUsuariosPadrao() {
        return usuario -> { throw new UsernameNotFoundException("Não há usuários de negócio no Worker"); };
    }
}
