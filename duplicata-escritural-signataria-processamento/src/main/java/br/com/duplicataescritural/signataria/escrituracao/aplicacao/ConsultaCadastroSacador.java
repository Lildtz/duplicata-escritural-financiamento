package br.com.duplicataescritural.signataria.escrituracao.aplicacao;

import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConsultaCadastroSacador {
    private final SacadorRepository sacadores;

    public ConsultaCadastroSacador(SacadorRepository sacadores) {
        this.sacadores = sacadores;
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean habilitado(UUID id, Cnpj cnpj) {
        return sacadores.existsByIdAndCnpjAndHabilitadoTrue(id, cnpj);
    }
}
