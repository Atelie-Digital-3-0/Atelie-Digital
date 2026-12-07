package br.com.ateliedigital.store.service;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.store.repository.AddressRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;
import java.util.UUID;

@Service
public class StoreShippingOriginsImpl implements StoreShippingOrigins {
    private final AddressRepository addresses;
    public StoreShippingOriginsImpl(AddressRepository addresses) { this.addresses = addresses; }

    @Override
    @Transactional(readOnly = true)
    public Origin origin(UUID storeId) {
        var address = addresses.findByStore_Id(storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Store origin not found"));
        if (address.getStore().getDeletedAt() != null) throw new ResourceNotFoundException("Store not active");
        var postalCode = address.getZipCode().replaceAll("\\D", "");
        var snapshot = new tools.jackson.databind.ObjectMapper().writeValueAsString(Map.of(
                "postalCode", postalCode, "street", address.getStreet(),
                "number", address.getNumber(), "neighborhood", address.getNeighborhood(),
                "city", address.getCity(), "state", address.getState()));
        return new Origin(postalCode, snapshot);
    }
}
