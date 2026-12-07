package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import java.util.UUID;

public interface CheckoutPixService {
    record Result(UUID checkoutId, UUID paymentId, PaymentStatus status, String brCode) {}
    Result issue(CheckoutDraftService.Result draft);
}
