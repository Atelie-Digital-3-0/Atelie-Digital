package br.com.ateliedigital.accounts.service;

import java.util.UUID;

/** Narrow accounts boundary used before a customer can buy or quote delivery. */
public interface CustomerAddressAccess {
    record Destination(String postalCode, String snapshot) {}
    void requireOwned(UUID accountId, UUID addressId);
    Destination destination(UUID accountId, UUID addressId);
}
