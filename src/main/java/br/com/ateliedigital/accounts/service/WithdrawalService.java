package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.model.Withdrawal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WithdrawalService {
    record View(UUID id, long amount, Long fee, Long netAmount, Withdrawal.Status status,
                Instant createdAt) {}
    View request(UUID storeId, UUID ownerId, String key, long amount);
    List<View> list(UUID storeId, UUID ownerId);
}
