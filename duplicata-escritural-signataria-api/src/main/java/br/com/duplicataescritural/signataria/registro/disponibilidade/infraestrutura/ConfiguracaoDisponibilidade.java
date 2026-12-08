package br.com.duplicataescritural.signataria.registro.disponibilidade.infraestrutura;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class ConfiguracaoDisponibilidade {

    @Bean
    CatalogoDisponibilidadeSimulado catalogoDisponibilidadeSimulado(Environment ambiente) {
        return Binder.get(ambiente)
                .bind("signataria.disponibilidade", Bindable.of(Propriedades.class),
                        new NoUnboundElementsBindHandler(BindHandler.DEFAULT))
                .map(Propriedades::catalogo)
                .orElseGet(() -> new CatalogoDisponibilidadeSimulado(
                        new Fonte("CATALOGO_LOCAL_VAZIO", "1", "SIGNATARIA_LOCAL"), List.of()));
    }

    @Bean
    MotorDisponibilidade motorDisponibilidade() {
        return new MotorDisponibilidade();
    }

    record Propriedades(String origem, String versao, String origemEscrituracao, List<Item> evidencias) {
        CatalogoDisponibilidadeSimulado catalogo() {
            var fonte = new Fonte(origem, versao, origemEscrituracao);
            var itens = evidencias == null ? List.<Item>of() : evidencias;
            return new CatalogoDisponibilidadeSimulado(fonte, itens.stream().map(item -> item.evidencia(fonte)).toList());
        }
    }

    record Item(UUID duplicataId, UUID sacadorId, String cnpjSacador, Instant referenciaEm, Instant validaAte,
            SituacaoDuplicata situacao, SituacaoPagamento pagamento, Comprometimento comprometimento,
            Bloqueio bloqueioSacador, Bloqueio bloqueioJudicial) {
        EvidenciaDisponibilidade evidencia(Fonte fonte) {
            var duplicata = new ReferenciaDuplicata(fonte.origemEscrituracao(), duplicataId, sacadorId, new Cnpj(cnpjSacador));
            return new EvidenciaDisponibilidade(duplicata, fonte, referenciaEm, validaAte,
                    situacao, pagamento, comprometimento, bloqueioSacador, bloqueioJudicial);
        }
    }
}
