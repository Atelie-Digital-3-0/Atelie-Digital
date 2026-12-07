package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.model.Withdrawal;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

public interface WithdrawalService {
    record Balance(long available, long blocked, long reserved, boolean development) {}
    record View(UUID id, long amount, Long fee, Long netAmount, Withdrawal.Status status,
                Instant createdAt) {}
    View request(UUID storeId, UUID ownerId, String key, long amount);
    Page<View> list(UUID storeId, UUID ownerId, Pageable pageable);
    Balance balance(UUID storeId, UUID ownerId);
}
