package br.com.ateliedigital.accounts.service;

import java.util.UUID;

public interface StorePaymentAccounts {
    String activeProviderId(UUID storeId);
}
