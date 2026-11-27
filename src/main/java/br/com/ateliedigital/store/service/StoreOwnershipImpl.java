package br.com.ateliedigital.store.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.store.repository.StoreRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import java.util.UUID;

@Service
public class StoreOwnershipImpl implements StoreOwnership {
    private final StoreRepository stores;
    public StoreOwnershipImpl(StoreRepository stores) { this.stores = stores; }
    @Override public void requireOwner(UUID storeId, UUID ownerId) {
        var store = stores.findByIdAndDeletedAtIsNull(storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Store not found"));
        if (!store.getArtisanId().equals(ownerId.toString())) {
            throw new AccessDeniedException("You do not own this store");
        }
    }
    @Override public UUID ownerId(UUID storeId) {
        var store = stores.findByIdAndDeletedAtIsNull(storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Store not found"));
        return UUID.fromString(store.getArtisanId());
    }
    @Override public UUID ownedStoreId(UUID ownerId) {
        return stores.findByArtisanIdAndDeletedAtIsNull(ownerId.toString())
                .orElseThrow(() -> new ResourceNotFoundException("Store not found")).getId();
    }
}
