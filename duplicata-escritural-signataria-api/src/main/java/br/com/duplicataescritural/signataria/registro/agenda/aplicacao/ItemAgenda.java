package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaEscrituracaoAgenda.FatosDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;

public record ItemAgenda(FatosDuplicata duplicata, EvidenciaDisponibilidade evidencia) { }
