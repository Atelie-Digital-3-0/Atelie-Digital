package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.model.SubAccount;
import java.util.UUID;

public interface SubAccountService {
    record View(UUID storeId, SubAccount.Status status, String providerId) {}
    View provision(UUID storeId, UUID ownerId);
    View get(UUID storeId, UUID ownerId);
}
