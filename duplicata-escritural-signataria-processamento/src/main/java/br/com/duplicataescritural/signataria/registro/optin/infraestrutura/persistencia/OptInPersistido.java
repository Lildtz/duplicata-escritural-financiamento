package br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.AutorCancelamento;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Cancelamento;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Manifestacao;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "opt_in_rde", schema = "escrituradora")
class OptInPersistido {
    @Id
    private UUID id;
    @Version
    private Long versao;

    private String identificadorExterno;
    @Column(updatable = false)
    private UUID financiadorId;
    @Column(updatable = false)
    private String financiadorCnpj;
    @Column(updatable = false)
    private UUID sacadorId;
    @Column(updatable = false)
    private String sacadorCnpj;
    @Column(updatable = false)
    private String codigoAutorizacao;
    @Column(updatable = false)
    private LocalDate dataAutorizacao;
    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private Abrangencia abrangencia;
    @Column(updatable = false)
    private Instant inicioVigencia;
    @Column(updatable = false)
    private Instant fimVigencia;
    @Column(updatable = false)
    private Instant informadoEm;
    @Column(updatable = false)
    private Instant limiteManifestacao;

    @Column(updatable = false)
    private UUID anuenciaFinanciadorId;
    @Column(updatable = false)
    private String anuenciaFinanciadorCnpj;
    @Column(updatable = false)
    private UUID anuenciaSacadorId;
    @Column(updatable = false)
    private String anuenciaSacadorCnpj;
    @Column(updatable = false)
    private String anuenciaCodigoAutorizacao;
    @Column(updatable = false)
    private LocalDate anuenciaDataAutorizacao;
    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private Abrangencia anuenciaAbrangencia;
    @Column(updatable = false)
    private Instant anuenciaInicioVigencia;
    @Column(updatable = false)
    private Instant anuenciaFimVigencia;

    @Enumerated(EnumType.STRING)
    private Estado resultadoManifestacao;
    @Enumerated(EnumType.STRING)
    private MotivoRecusa motivoRecusa;
    private Instant manifestadaEm;
    private Instant manifestacaoEfetivadaEm;
    @Enumerated(EnumType.STRING)
    private AutorCancelamento autorCancelamento;
    private Instant cancelamentoEfetivadoEm;

    protected OptInPersistido() { }

    OptInPersistido(OptIn optIn) {
        id = optIn.id();
        var dados = optIn.dados();
        financiadorId = dados.financiador().id();
        financiadorCnpj = dados.financiador().documento().valor();
        sacadorId = dados.sacador().id();
        sacadorCnpj = dados.sacador().cnpj().valor();
        codigoAutorizacao = dados.codigoAutorizacao();
        dataAutorizacao = dados.dataAutorizacao();
        abrangencia = dados.parametros().abrangencia();
        inicioVigencia = instanteExato(dados.parametros().inicioVigencia());
        fimVigencia = instanteExato(dados.parametros().fimVigencia());
        informadoEm = instanteExato(optIn.informadoEm());
        limiteManifestacao = instanteExato(optIn.limiteManifestacao());

        var anuencia = optIn.anuencia();
        anuenciaFinanciadorId = anuencia.financiador().id();
        anuenciaFinanciadorCnpj = anuencia.financiador().documento().valor();
        anuenciaSacadorId = anuencia.sacador().id();
        anuenciaSacadorCnpj = anuencia.sacador().cnpj().valor();
        anuenciaCodigoAutorizacao = anuencia.codigoAutorizacao();
        anuenciaDataAutorizacao = anuencia.dataAutorizacao();
        anuenciaAbrangencia = anuencia.parametrosAutorizados().abrangencia();
        anuenciaInicioVigencia = instanteExato(anuencia.parametrosAutorizados().inicioVigencia());
        anuenciaFimVigencia = instanteExato(anuencia.parametrosAutorizados().fimVigencia());
        atualizarFatos(optIn);
    }

    void atualizarFatos(OptIn optIn) {
        var manifestacao = optIn.manifestacao();
        var cancelamento = optIn.cancelamento();
        var manifestada = manifestacao.map(Manifestacao::manifestadaEm).map(OptInPersistido::instanteExato).orElse(null);
        var efetivada = manifestacao.map(Manifestacao::efetivadaEm).map(OptInPersistido::instanteExato).orElse(null);
        var cancelada = cancelamento.map(Cancelamento::efetivadoEm).map(OptInPersistido::instanteExato).orElse(null);
        identificadorExterno = optIn.identificadorExterno().orElse(null);
        resultadoManifestacao = manifestacao.map(Manifestacao::resultado).orElse(null);
        motivoRecusa = manifestacao.flatMap(Manifestacao::motivo).orElse(null);
        manifestadaEm = manifestada;
        manifestacaoEfetivadaEm = efetivada;
        autorCancelamento = cancelamento.map(Cancelamento::autor).orElse(null);
        cancelamentoEfetivadoEm = cancelada;
    }

    long versao() {
        return versao;
    }

    OptIn reconstituir() {
        var dados = new DadosOptIn(new Financiador(financiadorId, new Cnpj(financiadorCnpj)),
                new Sacador(sacadorId, new Cnpj(sacadorCnpj)), codigoAutorizacao, dataAutorizacao,
                new ParametrosOptIn(abrangencia, inicioVigencia, fimVigencia));
        var anuencia = new AnuenciaOptIn(new Financiador(anuenciaFinanciadorId, new Cnpj(anuenciaFinanciadorCnpj)),
                new Sacador(anuenciaSacadorId, new Cnpj(anuenciaSacadorCnpj)), anuenciaCodigoAutorizacao, anuenciaDataAutorizacao,
                new ParametrosOptIn(anuenciaAbrangencia, anuenciaInicioVigencia, anuenciaFimVigencia));
        var manifestacao = Optional.ofNullable(resultadoManifestacao).map(resultado ->
                new Manifestacao(resultado, Optional.ofNullable(motivoRecusa), manifestadaEm, manifestacaoEfetivadaEm));
        var cancelamento = Optional.ofNullable(autorCancelamento).map(autor -> new Cancelamento(autor, cancelamentoEfetivadoEm));
        return OptIn.reconstituir(id, dados, anuencia, informadoEm, limiteManifestacao,
                Optional.ofNullable(identificadorExterno), manifestacao, cancelamento);
    }

    private static Instant instanteExato(Instant instante) {
        if (instante.getNano() % 1_000 != 0) {
            throw new IllegalArgumentException("Instante do Opt-in deve ser representável em microssegundos");
        }
        return instante;
    }
}
