package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Diagnostico;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Tipo;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.VigenciaCivilOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioProcessamentoOptIn;
import br.com.duplicataescritural.signataria.seguranca.ParticipanteAutenticado;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("local")
public class ServicoConsultaOptIn {
    private final RepositorioOptIn optIns;
    private final RepositorioProcessamentoOptIn processamentos;

    public ServicoConsultaOptIn(RepositorioOptIn optIns, RepositorioProcessamentoOptIn processamentos) {
        this.optIns = optIns;
        this.processamentos = processamentos;
    }

    public Pagina listar(ParticipanteAutenticado ator, Cnpj documento, Filtros filtros) {
        var titular = IdentidadeOptIn.de(ator);
        if (!titular.documento().equals(documento)) {
            throw naoEncontrado();
        }
        var limites = filtros.dataFinal() == null ? null : VigenciaCivilOptIn.limitesDoFim(filtros.dataFinal());
        return optIns.listarDoTitular(titular, filtros, limites);
    }

    public OptIn detalhar(ParticipanteAutenticado ator, String referencia) {
        var titular = IdentidadeOptIn.de(ator);
        if (titular.papel() != ProcessamentoOptIn.Papel.SACADOR) {
            throw new AcessoOptIn(AcessoOptIn.Motivo.NEGADO);
        }
        return optIns.buscarDoTitular(titular, referencia).orElseThrow(ServicoConsultaOptIn::naoEncontrado).optIn();
    }

    public ProcessamentoConsultado consultarProcessamento(ParticipanteAutenticado ator, String referencia) {
        var titular = IdentidadeOptIn.de(ator);
        var tiposPermitidos = Arrays.stream(Tipo.values()).filter(tipo -> tipo.papel() == titular.papel()).toList();
        return processamentos.buscarDoSolicitante(titular, referencia, tiposPermitidos)
                .orElseThrow(ServicoConsultaOptIn::naoEncontrado);
    }

    private static AcessoOptIn naoEncontrado() {
        return new AcessoOptIn(AcessoOptIn.Motivo.NAO_ENCONTRADO);
    }

    public record Filtros(int pagina, int tamanho, String processamento, LocalDate dataFinal,
            Cnpj sacador, String codigo, String razaoSocial) { }

    public record Pagina(List<OptIn> optIns, long total) { }

    public record ProcessamentoConsultado(String referencia, Tipo tipo, Estado estado, Diagnostico diagnostico,
            Instant recebidoEm, Instant concluidoEm, String optInExterno) { }
}
