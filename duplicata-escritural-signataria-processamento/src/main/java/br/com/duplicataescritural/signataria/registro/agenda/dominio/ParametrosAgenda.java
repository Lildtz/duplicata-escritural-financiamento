package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;

public record ParametrosAgenda(Cnpj cnpjSacador, String nome, Abrangencia abrangencia, boolean termosAceitos,
        LocalDate vencimentoDe, LocalDate vencimentoAte, BigDecimal valorFaceDe, BigDecimal valorFaceAte) {
    private static final BigDecimal VALOR_MAXIMO = new BigDecimal("999999999999.99");

    public ParametrosAgenda {
        Objects.requireNonNull(cnpjSacador, "CNPJ do Sacador obrigatório");
        if (nome == null || nome.isBlank() || abrangencia != Abrangencia.AGENDA_ATIVA || !termosAceitos) {
            throw new IllegalArgumentException("A Agenda exige nome, abrangência ativa e aceite dos termos");
        }
        nome = nome.strip();
        valorFaceDe = normalizarValor(valorFaceDe);
        valorFaceAte = normalizarValor(valorFaceAte);
        if ((vencimentoDe != null && vencimentoAte != null && vencimentoDe.isAfter(vencimentoAte))
                || (valorFaceDe != null && valorFaceAte != null && valorFaceDe.compareTo(valorFaceAte) > 0)) {
            throw new IllegalArgumentException("Limites da Agenda em ordem inválida");
        }
    }

    public boolean abrange(LocalDate vencimento, BigDecimal valorFace) {
        return (vencimentoDe == null || !vencimento.isBefore(vencimentoDe))
                && (vencimentoAte == null || !vencimento.isAfter(vencimentoAte))
                && (valorFaceDe == null || valorFace.compareTo(valorFaceDe) >= 0)
                && (valorFaceAte == null || valorFace.compareTo(valorFaceAte) <= 0);
    }

    private static BigDecimal normalizarValor(BigDecimal valor) {
        if (valor == null) {
            return null;
        }
        if (valor.signum() < 0 || valor.compareTo(VALOR_MAXIMO) > 0) {
            throw new IllegalArgumentException("Faixa de valor de face inválida");
        }
        try {
            return valor.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException falha) {
            throw new IllegalArgumentException("Valor de face deve ser representável em centavos", falha);
        }
    }
}
