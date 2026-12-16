package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaEscrituracaoAgenda.FatosDuplicata;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.FotografiaFinanceira.CoberturaEfeitos;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.FotografiaFinanceira.Proveniencia;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira.Estado;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira.Motivo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Base;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Cobertura;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Consolidado;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Efeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Escopo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.TipoEfeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Valor;

public record AvaliacaoFinanceira(FotografiaFinanceira fotografia, boolean pertencaIndeterminada) {

    public static AvaliacaoFinanceira avaliar(FatosDuplicata duplicata, EvidenciaDisponibilidade categorica,
            Instant referencia, PertencaAgenda pertenca, Optional<EvidenciaFinanceira> consultada) {
        if (consultada.isEmpty()) {
            return semEvidencia(Motivo.EVIDENCIA_AUSENTE);
        }
        var evidencia = consultada.orElseThrow();
        var fatos = evidencia.declaracao();
        if (!categorica.duplicata().equals(evidencia.duplicata()) || !categorica.fonte().equals(evidencia.fonte())
                || fatos.id() == null || fatos.id().isBlank()
                || !vigente(fatos.referenciaEm(), fatos.validaAte(), referencia)
                || fatos.referenciaEm().isBefore(duplicata.escrituradaEm())) {
            return semEvidencia(Motivo.EVIDENCIA_INAPLICAVEL);
        }
        var situacao = fatos.situacao() == null || fatos.situacao() == SituacaoDuplicata.DESCONHECIDA
                ? categorica.situacao() : fatos.situacao();
        var pagamento = pagamentoEfetivo(fatos.pagamento(), categorica);
        boolean conflitoPagamento = contradizPagamento(pagamento, categorica);
        var saldo = medir(fatos.saldoRemanescente(), Base.PRINCIPAL_REMANESCENTE);
        var pago = medir(fatos.pagoAcumulado(), Base.PRINCIPAL_PAGO);
        boolean quitacaoContradita = situacao != SituacaoDuplicata.CANCELADA
                && categorica.pagamento() == SituacaoPagamento.LIQUIDADA
                && saldo.estado() == Estado.COMPROVADO && saldo.valor().signum() > 0;
        if (conflitoPagamento || incoerenteComSaldo(pagamento, saldo)) {
            saldo = MedidaFinanceira.contraditorio(Motivo.FATOS_INCOMPATIVEIS);
        }
        if (conflitoPagamento || incoerenteComPrincipalPago(pagamento, pago)) {
            pago = MedidaFinanceira.contraditorio(Motivo.FATOS_INCOMPATIVEIS);
        }

        var efeitos = validarEfeitos(fatos.efeitos(), duplicata, referencia);
        boolean comprometimentoAplicavel = efeitos.capturados().stream().anyMatch(efeito ->
                efeito.tipo() == TipoEfeito.COMPROMETIMENTO && incideSobreDuplicata(efeito));
        var comprometimentoCategorico = comprometimentoAplicavel ? Comprometimento.COMPROMETIDA : categorica.comprometimento();
        var outraClassificacao = new EvidenciaDisponibilidade(categorica.duplicata(), categorica.fonte(),
                fatos.referenciaEm(), fatos.validaAte(), situacao, pagamento, comprometimentoCategorico,
                categorica.bloqueioSacador(), categorica.bloqueioJudicial());
        boolean divergenciaPertenca = quitacaoContradita
                || pertenca != PertencaAgenda.avaliar(categorica.duplicata(), categorica.fonte(),
                        duplicata.escrituradaEm(), referencia, Optional.of(outraClassificacao));

        var comprometimento = consolidar(fatos.comprometimento(), efeitos, true, saldo, categorica);
        var conjunto = consolidar(fatos.conjuntoEfeitos(), efeitos, false, saldo, categorica);
        if (!consolidadosCompativeis(comprometimento, conjunto, efeitos.capturados())) {
            var contradicao = MedidaFinanceira.contraditorio(Motivo.CONSOLIDACAO_INCOMPATIVEL);
            comprometimento = contradicao;
            conjunto = contradicao;
        }
        var cobertura = new CoberturaEfeitos(efeitos.declarados(), cobertura(fatos.comprometimento()),
                cobertura(fatos.conjuntoEfeitos()));
        return new AvaliacaoFinanceira(new FotografiaFinanceira(FotografiaFinanceira.VERSAO,
                new Proveniencia(evidencia.duplicata(), evidencia.fonte(), fatos.id(), fatos.referenciaEm(), fatos.validaAte()),
                fatos.situacao(), fatos.pagamento(), saldo, pago, comprometimento, conjunto, cobertura, efeitos.capturados()),
                divergenciaPertenca);
    }

    private static Cobertura cobertura(Consolidado certificado) {
        return certificado == null ? null : certificado.cobertura();
    }

    private static AvaliacaoFinanceira semEvidencia(Motivo motivo) {
        return new AvaliacaoFinanceira(FotografiaFinanceira.semEvidencia(motivo), false);
    }

    public static boolean capturaCompativel(FotografiaFinanceira fotografia, FatosDuplicata duplicata,
            EvidenciaDisponibilidade categorica, Instant referencia) {
        if (PertencaAgenda.avaliar(categorica.duplicata(), categorica.fonte(), duplicata.escrituradaEm(), referencia,
                Optional.of(categorica)) != PertencaAgenda.PERTENCE) {
            return false;
        }
        var proveniencia = fotografia.proveniencia();
        if (proveniencia == null) {
            return true;
        }
        var efeitos = validarEfeitos(fotografia.efeitos(), duplicata, referencia);
        var pagamento = pagamentoEfetivo(fotografia.pagamento(), categorica);
        var saldo = fotografia.saldoRemanescente();
        var pago = fotografia.pagoAcumulado();
        var compromete = fotografia.comprometimento();
        var conjunto = fotografia.conjuntoEfeitos();
        return categorica.fonte().equals(proveniencia.fonte()) && categorica.duplicata().equals(proveniencia.duplicata())
                && vigente(proveniencia.referenciaEm(), proveniencia.validaAte(), referencia)
                && !proveniencia.referenciaEm().isBefore(duplicata.escrituradaEm())
                && efeitos.problemas().isEmpty() && efeitos.capturados().equals(fotografia.efeitos())
                && fotografia.situacao() != SituacaoDuplicata.CANCELADA && pagamento != SituacaoPagamento.LIQUIDADA
                && (!contradizPagamento(pagamento, categorica)
                        || saldo.estado() != Estado.COMPROVADO && pago.estado() != Estado.COMPROVADO)
                && !incoerenteComSaldo(pagamento, saldo) && !incoerenteComPrincipalPago(pagamento, pago)
                && consolidadoCompativel(compromete, saldo, efeitosPorMedida(efeitos, true), categorica, true)
                && consolidadoCompativel(conjunto, saldo, efeitos.capturados(), categorica, false)
                && consolidadosCompativeis(compromete, conjunto, efeitos.capturados());
    }

    private static MedidaFinanceira medir(Valor valor, Base base) {
        if (valor == null) {
            return MedidaFinanceira.desconhecido(Motivo.MEDIDA_AUSENTE);
        }
        return valor.valido(base) ? MedidaFinanceira.comprovado(valor.quantia())
                : MedidaFinanceira.contraditorio(Motivo.VALOR_INCOMPATIVEL);
    }

    private static boolean incoerenteComSaldo(SituacaoPagamento pagamento, MedidaFinanceira saldo) {
        if (saldo.estado() != Estado.COMPROVADO) {
            return false;
        }
        boolean zero = saldo.valor().signum() == 0;
        return pagamento == SituacaoPagamento.LIQUIDADA && !zero
                || pagamento == SituacaoPagamento.PARCIALMENTE_LIQUIDADA && zero;
    }

    private static SituacaoPagamento pagamentoEfetivo(SituacaoPagamento declarado, EvidenciaDisponibilidade categorica) {
        return declarado == null || declarado == SituacaoPagamento.DESCONHECIDA ? categorica.pagamento() : declarado;
    }

    private static boolean contradizPagamento(SituacaoPagamento pagamento, EvidenciaDisponibilidade categorica) {
        return categorica.pagamento() != SituacaoPagamento.DESCONHECIDA && pagamento != categorica.pagamento();
    }

    private static boolean incoerenteComPrincipalPago(SituacaoPagamento pagamento, MedidaFinanceira pago) {
        return pago.estado() == Estado.COMPROVADO && pagamento == SituacaoPagamento.PARCIALMENTE_LIQUIDADA
                && pago.valor().signum() == 0;
    }

    private static Efeitos validarEfeitos(List<Efeito> declarados, FatosDuplicata duplicata, Instant referencia) {
        var capturados = new LinkedHashMap<String, Efeito>();
        var problemas = new ArrayList<Problema>();
        if (declarados == null) {
            return new Efeitos(false, List.of(), List.of());
        }
        for (var efeito : declarados) {
            if (efeito.id() == null || efeito.id().isBlank() || efeito.tipo() == null
                    || !alvoCorresponde(efeito, duplicata)) {
                problemas.add(new Problema(efeito.tipo(), true));
                continue;
            }
            if (!vigente(efeito.referenciaEm(), efeito.validaAte(), referencia)
                    || efeito.alvo().escopo() == Escopo.DUPLICATA
                    && efeito.referenciaEm().isBefore(duplicata.escrituradaEm())) {
                problemas.add(new Problema(efeito.tipo(), false));
                continue;
            }
            if (efeito.valorNoEscopo() != null && !efeito.valorNoEscopo().valido(Base.PRINCIPAL_REMANESCENTE)) {
                problemas.add(new Problema(efeito.tipo(), true));
                continue;
            }
            var alocacao = efeito.alocacao();
            if (alocacao != null) {
                if (!duplicata.duplicataId().equals(alocacao.duplicataId()) || alocacao.valor() != null
                        && (!alocacao.valor().valido(Base.PRINCIPAL_REMANESCENTE)
                        || efeito.valorNoEscopo() != null && alocacao.valor().quantia()
                                .compareTo(efeito.valorNoEscopo().quantia()) > 0)) {
                    problemas.add(new Problema(efeito.tipo(), true));
                    continue;
                }
                if (alocacao.valor() == null || !vigente(alocacao.referenciaEm(), alocacao.validaAte(), referencia)
                        || alocacao.referenciaEm().isBefore(duplicata.escrituradaEm())
                        || alocacao.referenciaEm().isBefore(efeito.referenciaEm())) {
                    problemas.add(new Problema(efeito.tipo(), false));
                    efeito = efeito.semAlocacao();
                }
            }
            var anterior = capturados.putIfAbsent(efeito.id(), efeito);
            if (anterior != null && !anterior.equals(efeito)) {
                problemas.add(new Problema(efeito.tipo(), true));
                problemas.add(new Problema(anterior.tipo(), true));
            }
        }
        return new Efeitos(true, List.copyOf(capturados.values()), problemas);
    }

    private static boolean alvoCorresponde(Efeito efeito, FatosDuplicata duplicata) {
        var alvo = efeito.alvo();
        if (alvo == null || !duplicata.sacadorCnpj().valor().equals(alvo.cnpjSacador())) {
            return false;
        }
        if (alvo.escopo() == Escopo.DUPLICATA) {
            return duplicata.duplicataId().equals(alvo.duplicataId()) && alvo.cnpjSacado() == null
                    && alvo.vencimento() == null;
        }
        return alvo.escopo() == Escopo.UNIDADE && alvo.duplicataId() == null
                && duplicata.sacadoCnpj().valor().equals(alvo.cnpjSacado()) && duplicata.vencimento().equals(alvo.vencimento());
    }

    private static MedidaFinanceira consolidar(Consolidado certificado, Efeitos efeitos, boolean apenasComprometimento,
            MedidaFinanceira saldo, EvidenciaDisponibilidade categorica) {
        var problemas = efeitos.problemas().stream().filter(p -> !apenasComprometimento || p.tipo() == null
                || p.tipo() == TipoEfeito.COMPROMETIMENTO).toList();
        if (problemas.stream().anyMatch(Problema::contraditorio)) {
            return MedidaFinanceira.contraditorio(Motivo.EFEITOS_INCOMPATIVEIS);
        }
        var selecionados = efeitosPorMedida(efeitos, apenasComprometimento);
        boolean completa = efeitos.declarados() && problemas.isEmpty() && certificado != null
                && certificado.cobertura() == Cobertura.COMPLETA;
        if (contradizCategorias(selecionados, categorica, completa, apenasComprometimento)) {
            return MedidaFinanceira.contraditorio(Motivo.FATOS_INCOMPATIVEIS);
        }
        var medida = medir(certificado == null ? null : certificado.valor(), Base.PRINCIPAL_REMANESCENTE);
        if (medida.estado() == Estado.CONTRADITÓRIO) {
            return medida;
        }
        if (!completa) {
            return MedidaFinanceira.desconhecido(Motivo.COBERTURA_INSUFICIENTE);
        }
        if (selecionados.stream().anyMatch(efeito -> efeito.alocacao() == null)) {
            return MedidaFinanceira.desconhecido(Motivo.ALOCACAO_INSUFICIENTE);
        }
        return dentroDosLimites(medida, saldo, selecionados) ? medida
                : MedidaFinanceira.contraditorio(Motivo.CONSOLIDACAO_INCOMPATIVEL);
    }

    private static List<Efeito> efeitosPorMedida(Efeitos efeitos, boolean apenasComprometimento) {
        return apenasComprometimento ? efeitos.capturados().stream()
                .filter(efeito -> efeito.tipo() == TipoEfeito.COMPROMETIMENTO).toList() : efeitos.capturados();
    }

    private static boolean dentroDosLimites(MedidaFinanceira medida, MedidaFinanceira saldo, List<Efeito> efeitos) {
        if (medida.estado() != Estado.COMPROVADO) {
            return true;
        }
        var soma = MedidaFinanceira.ZERO;
        var maior = MedidaFinanceira.ZERO;
        for (var efeito : efeitos) {
            if (efeito.alocacao() == null) {
                return false;
            }
            var parcela = efeito.alocacao().valor().quantia();
            soma = soma.add(parcela);
            maior = maior.max(parcela);
        }
        return medida.valor().compareTo(maior) >= 0 && medida.valor().compareTo(soma) <= 0
                && (saldo.estado() != Estado.COMPROVADO || medida.valor().compareTo(saldo.valor()) <= 0);
    }

    private static boolean consolidadoCompativel(MedidaFinanceira medida, MedidaFinanceira saldo, List<Efeito> efeitos,
            EvidenciaDisponibilidade categorica, boolean apenasComprometimento) {
        return medida.estado() != Estado.COMPROVADO
                || !contradizCategorias(efeitos, categorica, true, apenasComprometimento)
                        && dentroDosLimites(medida, saldo, efeitos);
    }

    private static boolean consolidadosCompativeis(MedidaFinanceira comprometimento, MedidaFinanceira conjunto,
            List<Efeito> efeitos) {
        if (comprometimento.estado() != Estado.COMPROVADO || conjunto.estado() != Estado.COMPROVADO) {
            return true;
        }
        var demais = efeitos.stream().filter(efeito -> efeito.tipo() != TipoEfeito.COMPROMETIMENTO)
                .map(efeito -> efeito.alocacao().valor().quantia()).reduce(MedidaFinanceira.ZERO, BigDecimal::add);
        return comprometimento.valor().compareTo(conjunto.valor()) <= 0
                && conjunto.valor().compareTo(comprometimento.valor().add(demais)) <= 0;
    }

    private static boolean contradizCategorias(List<Efeito> efeitos, EvidenciaDisponibilidade categoria,
            boolean completa, boolean apenasComprometimento) {
        if (contradiz(efeitos, TipoEfeito.COMPROMETIMENTO, completa, categoria.comprometimento(),
                Comprometimento.SEM_COMPROMETIMENTO, Comprometimento.COMPROMETIDA)) {
            return true;
        }
        return !apenasComprometimento
                && (contradiz(efeitos, TipoEfeito.BLOQUEIO_SACADOR, completa, categoria.bloqueioSacador(),
                        EvidenciaDisponibilidade.Bloqueio.SEM_BLOQUEIO, EvidenciaDisponibilidade.Bloqueio.CONFIRMADO)
                || contradiz(efeitos, TipoEfeito.CONSTRICAO_JUDICIAL, completa, categoria.bloqueioJudicial(),
                        EvidenciaDisponibilidade.Bloqueio.SEM_BLOQUEIO, EvidenciaDisponibilidade.Bloqueio.CONFIRMADO));
    }

    private static boolean contradiz(List<Efeito> efeitos, TipoEfeito tipo, boolean completa,
            Enum<?> categoria, Enum<?> ausente, Enum<?> presente) {
        return categoria == ausente && efeitos.stream().anyMatch(e -> e.tipo() == tipo && incideSobreDuplicata(e))
                || categoria == presente && completa && efeitos.stream().noneMatch(e -> e.tipo() == tipo);
    }

    private static boolean incideSobreDuplicata(Efeito efeito) {
        return efeito.alvo().escopo() == Escopo.DUPLICATA
                || efeito.alocacao() != null && efeito.alocacao().valor().quantia().signum() > 0;
    }

    private static boolean vigente(Instant inicio, Instant fim, Instant referencia) {
        return inicio != null && fim != null && inicio.getNano() % 1_000 == 0 && fim.getNano() % 1_000 == 0
                && !inicio.isAfter(referencia) && referencia.isBefore(fim);
    }

    private record Problema(TipoEfeito tipo, boolean contraditorio) { }

    private record Efeitos(boolean declarados, List<Efeito> capturados, List<Problema> problemas) { }
}
