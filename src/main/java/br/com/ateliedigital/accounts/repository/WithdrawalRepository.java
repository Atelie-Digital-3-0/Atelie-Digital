package br.com.ateliedigital.accounts.repository;

import br.com.ateliedigital.accounts.model.Withdrawal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WithdrawalRepository extends JpaRepository<Withdrawal, UUID> {
    Optional<Withdrawal> findByExternalId(String externalId);
    List<Withdrawal> findBySubAccountIdOrderByCreatedAtDesc(UUID subAccountId);
    @Query("select coalesce(sum(w.amount), 0) from Withdrawal w where w.subAccountId = :subAccountId " +
            "and w.status in (br.com.ateliedigital.accounts.model.Withdrawal.Status.REQUESTED, " +
            "br.com.ateliedigital.accounts.model.Withdrawal.Status.PROCESSING, " +
            "br.com.ateliedigital.accounts.model.Withdrawal.Status.UNKNOWN)")
    long reservedAmount(UUID subAccountId);
}
