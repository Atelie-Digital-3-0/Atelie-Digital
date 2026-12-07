package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.service.CustomerAddressAccess;
import br.com.ateliedigital.orders.dtos.CheckoutRequest;
import br.com.ateliedigital.orders.entities.Payment;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.repositories.CheckoutRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.services.CheckoutDraftService;
import br.com.ateliedigital.orders.services.CheckoutOperationsImpl;
import br.com.ateliedigital.orders.services.CheckoutPixService;
import br.com.ateliedigital.orders.services.PaymentWebhookIngestion;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckoutOperationsTest {
    @Test void validatesAddressBeforeDraftAndReturnsPix() {
        var addresses = mock(CustomerAddressAccess.class);
        var drafts = mock(CheckoutDraftService.class);
        var pix = mock(CheckoutPixService.class);
        var service = new CheckoutOperationsImpl(addresses, drafts, pix,
                mock(CheckoutRepository.class), mock(PaymentRepository.class), mock(PaymentWebhookIngestion.class));
        var customer = UUID.randomUUID();
        var address = UUID.randomUUID();
        var request = new CheckoutRequest(address, List.of(), List.of());
        var draft = new CheckoutDraftService.Result(UUID.randomUUID(), UUID.randomUUID(), true);
        when(drafts.create(customer, "key", request)).thenReturn(draft);
        when(pix.issue(draft)).thenReturn(new CheckoutPixService.Result(draft.checkoutId(), draft.paymentId(),
                PaymentStatus.PENDING, "PIX"));
        var response = service.create(customer, "key", request);
        assertEquals(draft.checkoutId(), response.checkoutId());
        assertEquals("PIX", response.brCode());
        var order = inOrder(addresses, drafts, pix);
        order.verify(addresses).requireOwned(customer, address);
        order.verify(drafts).create(customer, "key", request);
        order.verify(pix).issue(draft);
    }

    @Test void rejectedAddressNeverReservesOrCharges() {
        var addresses = mock(CustomerAddressAccess.class);
        var drafts = mock(CheckoutDraftService.class);
        var pix = mock(CheckoutPixService.class);
        var service = new CheckoutOperationsImpl(addresses, drafts, pix,
                mock(CheckoutRepository.class), mock(PaymentRepository.class), mock(PaymentWebhookIngestion.class));
        var customer = UUID.randomUUID();
        var address = UUID.randomUUID();
        var request = new CheckoutRequest(address, List.of(), List.of());
        doThrow(new IllegalStateException("Not owned")).when(addresses).requireOwned(customer, address);
        assertThrows(IllegalStateException.class, () -> service.create(customer, "key", request));
        verifyNoInteractions(drafts, pix);
    }

    @Test void earlyWebhookConfirmationIsReturnedInCheckoutResponse() {
        var addresses = mock(CustomerAddressAccess.class);
        var drafts = mock(CheckoutDraftService.class);
        var pix = mock(CheckoutPixService.class);
        var payments = mock(PaymentRepository.class);
        var webhooks = mock(PaymentWebhookIngestion.class);
        var service = new CheckoutOperationsImpl(addresses, drafts, pix,
                mock(CheckoutRepository.class), payments, webhooks);
        var customer = UUID.randomUUID();
        var request = new CheckoutRequest(UUID.randomUUID(), List.of(), List.of());
        var draft = new CheckoutDraftService.Result(UUID.randomUUID(), UUID.randomUUID(), true);
        var confirmed = mock(Payment.class);
        when(drafts.create(customer, "key", request)).thenReturn(draft);
        when(pix.issue(draft)).thenReturn(new CheckoutPixService.Result(draft.checkoutId(), draft.paymentId(),
                PaymentStatus.PENDING, "PIX"));
        when(webhooks.recoverForPayment(draft.paymentId())).thenReturn(1);
        when(payments.findById(draft.paymentId())).thenReturn(java.util.Optional.of(confirmed));
        when(confirmed.status()).thenReturn(PaymentStatus.PAID);
        when(confirmed.brCode()).thenReturn("PIX");

        assertEquals(PaymentStatus.PAID, service.create(customer, "key", request).paymentStatus());
        verify(webhooks).recoverForPayment(draft.paymentId());
    }

}
