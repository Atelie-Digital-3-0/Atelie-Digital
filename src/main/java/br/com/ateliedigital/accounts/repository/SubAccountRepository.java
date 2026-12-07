package br.com.ateliedigital.accounts.repository;

import br.com.ateliedigital.accounts.model.SubAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.Optional;
import java.util.UUID;

public interface SubAccountRepository extends JpaRepository<SubAccount, UUID> {
    Optional<SubAccount> findByStoreId(UUID storeId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select s from SubAccount s where s.storeId = :storeId")
    Optional<SubAccount> lockByStoreId(UUID storeId);
    java.util.List<SubAccount> findTop50ByStatusOrderByCreatedAtAsc(SubAccount.Status status);
}
