package br.com.duplicataescritural.signataria.registro.optin.api;

import java.util.Map;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import br.com.duplicataescritural.signataria.PapelOperacional;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@Conditional(PapelOperacional.ComApi.class)
@Profile("local")
class ConfiguracaoOpenApiRde {
    @Bean
    OpenApiCustomizer respostasRde() {
        return api -> {
            var componentes = api.getComponents();
            ModelConverters.getInstance().readAll(ContratoOptIn.Recibo.class).forEach(componentes::addSchemas);
            Map.of("RequisicaoRde", "Requisição inválida ou fora do subconjunto.",
                    "RecursoRde", "Recurso inexistente ou alheio.",
                    "RepresentacaoRde", "A representação solicitada não está disponível.",
                    "MidiaRde", "O comando exige application/json.",
                    "FalhaRde", "Falha interna sem detalhes do processamento.",
                    "IndisponibilidadeRde", "Indisponibilidade transitória. O recebimento pode ter resultado desconhecido.")
                    .forEach((nome, descricao) -> componentes.addResponses(nome, semCache(new ApiResponse().description(descricao)
                            .content(new Content().addMediaType("application/problem+json", new MediaType()
                                    .schema(new Schema<>().$ref("#/components/schemas/ErroSeguranca")))))));
            componentes.addResponses("ReciboRde", semCache(new ApiResponse()
                    .description("Comando gravado. O efeito assíncrono ainda pode ser rejeitado.")
                    .addHeaderObject("Location", new Header().schema(new StringSchema()
                            .example("/solicitacao/v1/processamentos?idProcessamento=q7K2fN4mX6DdA9sY3wQp")))
                    .content(new Content().addMediaType("application/json", new MediaType()
                            .schema(new Schema<>().$ref("#/components/schemas/Recibo"))
                            .example(exemplo("""
                                {"data":{"idProcessamento":"q7K2fN4mX6DdA9sY3wQp",
                                    "dataHoraProcessamento":"2026-12-08T15:00:00Z"},
                                 "meta":{"requestDateTime":"2026-12-08T15:00:00Z"}}
                                """))))));
            var acompanhamento = api.getPaths().get(RotasOptIn.PROCESSAMENTOS).getGet().getResponses();
            semCache(acompanhamento.get("200"));
            acompanhamento.get("200").getContent().get("application/json").example(exemplo("""
                    {"data":[{"idProcessamento":"q7K2fN4mX6DdA9sY3wQp","tipoSolicitacao":"OPT_IN","status":"4",
                        "dataHoraCriacao":"2026-12-08T15:00:00Z","dataHoraConclusao":"2026-12-08T15:00:01Z",
                        "idUnicosolicitacao":"4d7bb724-7098-463f-9cb2-2959be3b481e"}]}
                    """));
            semCache(api.getPaths().get(RotasOptIn.LISTA).getGet().getResponses().get("200"));
            semCache(api.getPaths().get(RotasOptIn.DETALHE).getGet().getResponses().get("200"));
        };
    }

    private static Object exemplo(String json) {
        return new JsonMapper().readValue(json, Object.class);
    }

    private static ApiResponse semCache(ApiResponse resposta) {
        return resposta.addHeaderObject("Cache-Control", new Header()
                .schema(new StringSchema().example("no-store")));
    }
}
