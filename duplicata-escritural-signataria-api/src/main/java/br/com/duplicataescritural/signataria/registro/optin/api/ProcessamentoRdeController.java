package br.com.duplicataescritural.signataria.registro.optin.api;

import java.io.IOException;

import br.com.duplicataescritural.signataria.PapelOperacional;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.api.ContratoOptIn.Acompanhamento;
import br.com.duplicataescritural.signataria.seguranca.ParticipanteAutenticado;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static br.com.duplicataescritural.signataria.registro.api.PadroesRde.*;

@RestController
@Conditional(PapelOperacional.ComApi.class)
@Profile("local")
@SecurityRequirement(name = "BearerLocal")
@Tag(name = "Opt-in RDE local")
public class ProcessamentoRdeController {
    private final ServicoConsultaOptIn consultas;

    public ProcessamentoRdeController(ServicoConsultaOptIn consultas) {
        this.consultas = consultas;
    }

    @GetMapping(RotasOptIn.PROCESSAMENTOS)
    @Operation(summary = "Consultar processamento RDE", description = "Leitura imediata pelo solicitante original. "
            + "O acesso do Sacador e o envelope são hipóteses locais. O filtro 3 é aceito sem resultados parciais.")
    @Parameters({
        @Parameter(name = "idProcessamento", required = true, schema = @Schema(pattern = PROCESSAMENTO)),
        @Parameter(name = "status", schema = @Schema(allowableValues = {"1", "2", "3", "4"}))})
    @ApiResponse(responseCode = "200", description = "Resultado do processamento ou lista vazia pelo filtro",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = Acompanhamento.class)))
    @ApiResponse(responseCode = "400", ref = "#/components/responses/RequisicaoRde")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/NaoAutenticado")
    @ApiResponse(responseCode = "403", ref = "#/components/responses/PapelNegado")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/RecursoRde")
    @ApiResponse(responseCode = "406", ref = "#/components/responses/RepresentacaoRde")
    @ApiResponse(responseCode = "500", ref = "#/components/responses/FalhaRde")
    @ApiResponse(responseCode = "503", ref = "#/components/responses/IndisponibilidadeRde")
    public ResponseEntity<Acompanhamento> consultar(@Parameter(hidden = true) @AuthenticationPrincipal ParticipanteAutenticado ator,
            HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        semCorpo(pedido);
        var query = query(pedido, "idProcessamento", "status");
        var referencia = referenciaProcessamento(valor(query, "idProcessamento"));
        var status = valor(query, "status");
        exigir(status == null || status.matches("[1-4]"));
        var resultado = MapeamentoOptIn.acompanhamento(consultas.consultarProcessamento(ator, referencia), status);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(resultado);
    }
}
