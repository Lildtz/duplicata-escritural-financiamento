package br.com.duplicataescritural.financiamento.consultarecebiveis.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Operações individuais do Financiador na Signatária contratada. */
public interface GatewayRde {
    Recibo informarOptIn(InformeOptIn informe);
    Pagina<OptIn> consultarOptIns(String cnpjFinanciador, String cnpjSacador, Paginacao paginacao);
    Optional<ProcessamentoOptIn> consultarProcessamentoOptIn(String idProcessamento);
    Recibo solicitarOptOut(String idOptIn);

    Recibo solicitarAgenda(SolicitacaoAgenda solicitacao);
    ProcessamentoAgenda consultarProcessamentoAgenda(String idProcessamento);
    Pagina<Agenda> listarAgendas(Paginacao paginacao);
    DetalheAgenda consultarAgenda(String idAgenda, Paginacao paginacao);
    ResumoCarteira consultarCarteira(String idAgenda, String idCarteira);
    BuscaDuplicata consultarDuplicata(String idAgenda, String idCarteira, String iud,
            LocalDate vencimento, Paginacao paginacao);

    record InformeOptIn(String cnpjFinanciador, String cnpjSacador, String codigoAutorizacao,
            LocalDate dataAutorizacao, LocalDate inicioVigencia, LocalDate fimVigencia) { }
    record SolicitacaoAgenda(String idOptIn, String cnpjSacador, String nome, boolean termosAceitos,
            LocalDate vencimentoInicial, LocalDate vencimentoFinal, BigDecimal valorMinimo, BigDecimal valorMaximo) { }
    record Recibo(String idProcessamento) { }

    record Paginacao(int pagina, int tamanho) {
        public Paginacao {
            if (pagina < 1 || tamanho < 1 || tamanho > 100) {
                throw new IllegalArgumentException("Paginação RDE inválida");
            }
        }
    }
    record Pagina<T>(List<T> itens, Paginacao paginacao, long totalRegistros, long totalPaginas, Instant consultadaEm) {
        public Pagina { itens = List.copyOf(itens); }
    }

    enum EstadoOptIn {
        PENDENTE_APROVACAO, APROVADO_SACADOR, RECUSADO_SACADOR, CANCELADO_SACADOR, CANCELADO_FINANCIADOR, VENCIDO
    }
    record OptIn(String idOptIn, String codigoAutorizacao, LocalDate dataAutorizacao, EstadoOptIn estado,
            LocalDate inicioVigencia, LocalDate fimVigencia) { }

    enum TipoComandoOptIn { OPT_IN, OPT_OUT_FINANCIADOR }
    enum EstadoComandoOptIn { EM_PROCESSAMENTO, CONCLUIDO, REJEITADO, FALHA_TECNICA }
    enum MotivoComandoOptIn {
        ANUENCIA_NAO_VALIDADA, PARTICIPANTE_INDISPONIVEL, DADOS_NAO_VALIDOS, OPERACAO_NAO_PERMITIDA,
        PRAZO_DE_MANIFESTACAO_ENCERRADO, VIGENCIA_ENCERRADA, CANCELAMENTO_NAO_PERMITIDO, PROCESSAMENTO_INDISPONIVEL
    }
    record ProcessamentoOptIn(String idProcessamento, TipoComandoOptIn tipo, EstadoComandoOptIn estado,
            Instant recebidoEm, Instant concluidoEm, String idOptIn, MotivoComandoOptIn motivo) { }

    enum EstadoProcessamentoAgenda { PROCESSANDO, CONCLUIDO, ERRO }
    record ProcessamentoAgenda(String idProcessamento, EstadoProcessamentoAgenda estado,
            Instant solicitadaEm, Instant consultadaEm) { }

    enum EstadoAgenda { EM_PROCESSAMENTO, DISPONIVEL }
    record Agenda(String idAgenda, String idProcessamento, String nome, EstadoAgenda estado, Instant atualizadaEm) { }
    record DetalheAgenda(String idAgenda, String idProcessamento, String nome, Pagina<Carteira> carteiras) { }
    record Carteira(String idCarteira, String cnpjSacador, long quantidadeDuplicatas, List<String> cnpjsSacados) {
        public Carteira { cnpjsSacados = List.copyOf(cnpjsSacados); }
    }

    enum EstadoMedida { COMPROVADO, DESCONHECIDO, CONTRADITORIO }
    record Medida(EstadoMedida estado, BigDecimal valor) { }
    record MedidasFinanceiras(Medida saldoRemanescente, Medida principalPago,
            Medida principalComprometido, Medida principalSobEfeitos) { }
    enum VersaoFotografia { LEGADA, VERSIONADA }
    record Fotografia(Instant referenciaEm, Instant consultadaEm, VersaoFotografia versao) { }
    record ResumoCarteira(String idAgenda, String idCarteira, String cnpjSacador, long quantidadeDuplicatas,
            long quantidadeUnidades, BigDecimal valorNominalTotal, MedidasFinanceiras medidas, Fotografia fotografia) { }
    record Unidade(LocalDate vencimento, long quantidadeDuplicatas, BigDecimal valorNominalTotal,
            MedidasFinanceiras medidas) { }
    record Duplicata(String iud, String cnpjSacado, BigDecimal valorFace, Unidade unidade, MedidasFinanceiras medidas) { }
    record BuscaDuplicata(Pagina<Duplicata> duplicatas, Fotografia fotografia) { }
}
