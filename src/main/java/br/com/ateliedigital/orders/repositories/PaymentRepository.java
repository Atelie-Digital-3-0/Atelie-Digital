package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    List<Payment> findByCheckoutId(UUID checkoutId);
    Optional<Payment> findTopByCheckoutIdOrderByAttemptNumberDesc(UUID checkoutId);
    Optional<Payment> findByProviderExternalId(String externalId);
}
