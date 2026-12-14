package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.ProcessamentoEscrituracao;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true)
public interface ProcessamentoEscrituracaoRepository extends JpaRepository<ProcessamentoEscrituracao, UUID> {

    Optional<ProcessamentoEscrituracao> findBySacadorIdAndOperacaoAndChaveIdempotencia(
            UUID sacadorId, String operacao, String chaveIdempotencia);

    Optional<ProcessamentoEscrituracao> findByIdAndSacadorId(UUID id, UUID sacadorId);

    // ON CONFLICT mantém a transação utilizável quando duas requisições disputam a mesma chave.
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying
    @Query(value = """
            INSERT INTO escrituradora.processamento_escrituracao
                (id, sacador_id, operacao, chave_idempotencia, dados, sacador_no_recebimento,
                 recebido_em, proxima_execucao_em, estado)
            VALUES (:id, :sacador, 'ESCRITURACAO_MANUAL', :chave, CAST(:dados AS jsonb),
                CAST(:fotografia AS jsonb), :recebidoEm, :recebidoEm, 'PENDENTE')
            ON CONFLICT ON CONSTRAINT uk_processamento_idempotencia DO NOTHING
            """, nativeQuery = true)
    int inserirSeAusente(UUID id, UUID sacador, String chave, String dados, String fotografia, OffsetDateTime recebidoEm);

    // JPA não expressa SKIP LOCKED: cada consumidor reserva uma linha disponível, sem esperar pelos demais.
    @Query(value = """
            SELECT * FROM escrituradora.processamento_escrituracao
            WHERE (estado = 'PENDENTE' AND proxima_execucao_em <= :agora)
               OR (estado = 'EM_PROCESSAMENTO' AND reserva_expira_em <= :agora)
            ORDER BY proxima_execucao_em, recebido_em, id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<ProcessamentoEscrituracao> buscarElegivel(Instant agora);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ProcessamentoEscrituracao p where p.id = :id")
    Optional<ProcessamentoEscrituracao> bloquear(UUID id);
}
