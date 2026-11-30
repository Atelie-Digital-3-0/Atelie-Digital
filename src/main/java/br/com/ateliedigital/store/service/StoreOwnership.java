package br.com.ateliedigital.store.service;

import java.util.UUID;

/** Store module boundary used by payment account operations. */
public interface StoreOwnership {
    void requireOwner(UUID storeId, UUID ownerId);
    UUID ownerId(UUID storeId);
    UUID ownedStoreId(UUID ownerId);
}
