package br.com.ateliedigital.accounts.repository;

import br.com.ateliedigital.accounts.model.WithdrawalEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WithdrawalEventRepository extends JpaRepository<WithdrawalEvent, UUID> {
    Optional<WithdrawalEvent> findByEventId(String eventId);
    List<WithdrawalEvent> findByProcessedAtIsNullOrderByReceivedAtAsc(Pageable pageable);
}
