package br.com.ateliedigital.product.api;

import java.util.UUID;

/**
 * Porta do modulo product para validar, sem acoplamento direto a entidades de orders,
 * se um cliente ja comprou e recebeu determinado produto.
 */
public interface PurchaseValidationPort {

    boolean hasPurchasedAndReceivedProduct(UUID userId, UUID productId);
}
