package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Checkout;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.UUID;

public interface CheckoutRepository extends JpaRepository<Checkout, UUID> {
    Optional<Checkout> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);
    Optional<Checkout> findByIdAndCustomerId(UUID id, UUID customerId);

    /** Acquire checkout before payment locks, always inside an application transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Checkout c where c.id = :id")
    Optional<Checkout> lockById(@Param("id") UUID id);
}
