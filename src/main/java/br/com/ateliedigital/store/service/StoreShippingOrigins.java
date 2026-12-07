package br.com.ateliedigital.store.service;

import java.util.UUID;

public interface StoreShippingOrigins {
    record Origin(String postalCode, String snapshot) {}
    Origin origin(UUID storeId);
}
