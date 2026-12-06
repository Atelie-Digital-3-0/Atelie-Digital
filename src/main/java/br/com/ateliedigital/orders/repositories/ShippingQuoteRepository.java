package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.ShippingQuote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ShippingQuoteRepository extends JpaRepository<ShippingQuote, UUID> {
}
