package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.util.HashSet;
import java.util.List;

import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DeferredImportSelector;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@Profile("local")
@ConditionalOnProperty(prefix = "financiamento.intencao", name = "habilitada", havingValue = "true")
@EnableConfigurationProperties(DataSourceProperties.class)
@Import(ConfiguracaoRegistroIntencao.ImportarFlyway.class)
class ConfiguracaoRegistroIntencao {
    // A autoconfiguração do Flyway precisa encontrar a definição do datasource.
    static class ImportarFlyway implements DeferredImportSelector {
        @Override
        public String[] selectImports(AnnotationMetadata metadata) {
            return new String[] { FlywayAutoConfiguration.class.getName() };
        }
    }

    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource dataSource(DataSourceProperties propriedades) {
        return propriedades.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    @Bean
    ServicoRegistroIntencao servicoRegistroIntencao(Environment ambiente, ServicoPlanejamentoFinanciamento planejamento,
            RevisoesIntencao revisoes, PlatformTransactionManager transacoes, JsonMapper json) {
        var cnpjDaCredencial = ambiente.getRequiredProperty("financiamento.signataria.cnpj-financiador");
        var vinculos = Binder.get(ambiente).bind("financiamento.intencao.vinculos", Bindable.listOf(VinculoIntencao.class))
                .orElse(List.of());
        var chaves = new HashSet<List<String>>();
        if (vinculos.isEmpty() || vinculos.stream().anyMatch(vinculo ->
                !vinculo.cnpjFinanciador().equalsIgnoreCase(cnpjDaCredencial)
                        || !chaves.add(List.of(vinculo.emissor(), vinculo.sujeito(), vinculo.referenciaAgenda())))) {
            throw new IllegalStateException("Registro de intenção exige vínculos únicos do Financiador da credencial RDE");
        }
        return new ServicoRegistroIntencao(planejamento, revisoes, transacoes, json, vinculos);
    }
}
