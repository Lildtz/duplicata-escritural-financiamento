package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Papel;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import br.com.duplicataescritural.signataria.seguranca.ParticipanteAutenticado;
import br.com.duplicataescritural.signataria.seguranca.SacadorAutenticado;

public record IdentidadeOptIn(Papel papel, UUID id, Cnpj documento) {
    static IdentidadeOptIn de(ParticipanteAutenticado ator) {
        if (ator instanceof SacadorAutenticado sacador && sacador.sacador().habilitado()) {
            return new IdentidadeOptIn(Papel.SACADOR, sacador.sacador().id(), sacador.sacador().cnpj());
        }
        if (ator instanceof FinanciadorAutenticado financiador && financiador.documento().isPresent()) {
            return new IdentidadeOptIn(Papel.FINANCIADOR, financiador.id(), financiador.documento().orElseThrow());
        }
        throw new AcessoOptIn(AcessoOptIn.Motivo.NEGADO);
    }
}
