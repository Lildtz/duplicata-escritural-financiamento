package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.time.Instant;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.intencaofinanciamento.ServicoRegistroIntencao.Operador;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "revisao_intencao_financiamento")
class RevisaoIntencao {
    enum Estado { EM_REVISAO, CANCELADA, REGISTRADA }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;
    @Column(updatable = false)
    String emissor;
    @Column(updatable = false)
    String sujeito;
    @Column(updatable = false)
    String referenciaAgenda;
    @Column(updatable = false)
    String cnpjFinanciador;
    @Column(updatable = false)
    String cnpjSacador;
    @Column(updatable = false)
    String idProcessamento;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(updatable = false)
    String conteudo;
    @Column(updatable = false)
    Instant criadaEm;
    @Column(updatable = false)
    Instant expiraEm;
    @Enumerated(EnumType.STRING)
    Estado estado;
    Instant confirmadaEm;

    protected RevisaoIntencao() { }

    RevisaoIntencao(Operador operador, VinculoIntencao vinculo, String conteudo, Instant agora, Instant expiraEm) {
        emissor = operador.emissor();
        sujeito = operador.sujeito();
        referenciaAgenda = vinculo.referenciaAgenda();
        cnpjFinanciador = vinculo.cnpjFinanciador();
        cnpjSacador = vinculo.cnpjSacador();
        idProcessamento = vinculo.idProcessamento();
        this.conteudo = conteudo;
        criadaEm = agora;
        this.expiraEm = expiraEm;
        estado = Estado.EM_REVISAO;
    }

    boolean mesmoVinculo(VinculoIntencao vinculo) {
        return cnpjFinanciador.equals(vinculo.cnpjFinanciador()) && cnpjSacador.equals(vinculo.cnpjSacador())
                && idProcessamento.equals(vinculo.idProcessamento());
    }

    boolean expiradaEm(Instant instante) {
        return !instante.isBefore(expiraEm);
    }
}
