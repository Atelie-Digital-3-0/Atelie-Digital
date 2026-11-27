package br.com.ateliedigital.accounts.repository;

import br.com.ateliedigital.accounts.model.SubAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SubAccountRepository extends JpaRepository<SubAccount, UUID> {
    Optional<SubAccount> findByStoreId(UUID storeId);
}
