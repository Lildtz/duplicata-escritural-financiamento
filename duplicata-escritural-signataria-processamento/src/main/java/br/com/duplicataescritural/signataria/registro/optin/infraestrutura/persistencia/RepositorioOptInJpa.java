package br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface RepositorioOptInJpa extends JpaRepository<OptInPersistido, UUID> {
    Optional<OptInPersistido> findByIdentificadorExterno(String identificador);

    Optional<OptInPersistido> findByIdentificadorExternoAndFinanciadorIdAndFinanciadorCnpj(
            String identificador, UUID financiador, String cnpj);

    Optional<OptInPersistido> findByIdentificadorExternoAndSacadorIdAndSacadorCnpj(
            String identificador, UUID sacador, String cnpj);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<OptInPersistido> findCompartilhadoByIdentificadorExternoAndFinanciadorIdAndFinanciadorCnpj(
            String referencia, UUID financiador, String cnpj);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<OptInPersistido> findCompartilhadoByIdentificadorExternoAndSacadorIdAndSacadorCnpj(
            String referencia, UUID sacador, String cnpj);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<OptInPersistido> findCompartilhadoByIdAndFinanciadorIdAndFinanciadorCnpj(
            UUID id, UUID financiador, String cnpj);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<OptInPersistido> findCompartilhadoByIdAndSacadorIdAndSacadorCnpj(
            UUID id, UUID sacador, String cnpj);
}
