package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.service.CustomerAddressAccess;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;

import java.util.UUID;

public class CheckoutOperationsImpl implements CheckoutOperations {
    private final CustomerAddressAccess addresses;
    private final CheckoutDraftService drafts;
    private final CheckoutPixService pix;
    private final CheckoutRepository checkouts;
    private final PaymentRepository payments;
    public CheckoutOperationsImpl(CustomerAddressAccess addresses, CheckoutDraftService drafts,
                                  CheckoutPixService pix, CheckoutRepository checkouts,
                                  PaymentRepository payments) {
        this.addresses = addresses;
        this.drafts = drafts;
        this.pix = pix;
        this.checkouts = checkouts;
        this.payments = payments;
    }

    @Override public CheckoutView create(UUID customerId, String key, CheckoutRequest request) {
        if (customerId == null || request == null) throw new IllegalArgumentException("Customer and checkout required");
        addresses.requireOwned(customerId, request.addressId());
        var draft = drafts.create(customerId, key, request);
        var payment = pix.issue(draft);
        return new CheckoutView(draft.checkoutId(), draft.paymentId(), payment.status(),
                payment.brCode(), draft.created());
    }

    @Override public CheckoutView get(UUID customerId, UUID checkoutId) {
        var checkout = checkouts.findByIdAndCustomerId(checkoutId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Checkout not found"));
        var payment = payments.findTopByCheckoutIdOrderByAttemptNumberDesc(checkout.id())
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        return new CheckoutView(checkout.id(), payment.id(), payment.status(), payment.brCode(), false);
    }
}
