package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface RevisoesIntencao extends JpaRepository<RevisaoIntencao, UUID> {
    Optional<RevisaoIntencao> findByIdAndEmissorAndSujeitoAndReferenciaAgenda(
            UUID id, String emissor, String sujeito, String referenciaAgenda);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RevisaoIntencao> findForUpdateByIdAndEmissorAndSujeitoAndReferenciaAgenda(
            UUID id, String emissor, String sujeito, String referenciaAgenda);

    // Obtém o instante do primário depois da aquisição do lock.
    @Query(value = "select cast(extract(epoch from clock_timestamp()) * 1000000 as bigint)", nativeQuery = true)
    long agoraEmMicros();
}
