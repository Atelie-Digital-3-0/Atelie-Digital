package br.com.ateliedigital.accounts.service;

import java.util.UUID;

/** Narrow accounts boundary used before a customer can buy or quote delivery. */
public interface CustomerAddressAccess {
    void requireOwned(UUID accountId, UUID addressId);
}
