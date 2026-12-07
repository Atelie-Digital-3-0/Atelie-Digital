package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import java.time.Instant;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    List<Payment> findByCheckoutId(UUID checkoutId);
    List<Payment> findByCheckoutIdIn(List<UUID> checkoutIds);
    Optional<Payment> findTopByCheckoutIdOrderByAttemptNumberDesc(UUID checkoutId);
    Optional<Payment> findByProviderExternalId(String externalId);
    @Query("""
            select p.id from Payment p
            where (p.status = br.com.ateliedigital.orders.enums.PaymentStatus.PENDING
                    and (p.nextReconcileAt is null or p.nextReconcileAt <= :now))
               or (p.status = br.com.ateliedigital.orders.enums.PaymentStatus.CREATION_UNKNOWN and p.nextReconcileAt <= :now)
            order by p.createdAt, p.id
            """)
    List<UUID> findDueForReconciliation(@Param("now") Instant now, Pageable pageable);
}
