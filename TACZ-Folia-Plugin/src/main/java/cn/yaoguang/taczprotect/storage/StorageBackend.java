package cn.yaoguang.taczprotect.storage;

import cn.yaoguang.taczprotect.domain.GunEligibilityRecord;
import cn.yaoguang.taczprotect.payment.PaymentTransaction;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface StorageBackend extends AutoCloseable {
    void initialize();
    Optional<GunEligibilityRecord> find(UUID playerId);
    Collection<GunEligibilityRecord> findAll();
    GunEligibilityRecord transactRenew(UUID playerId, Duration duration, String operationKey, Instant now);
    GunEligibilityRecord setPaused(UUID playerId, boolean paused, String operationKey, Instant now);
    /** @return false when the player has no eligibility record to update. */
    boolean setAutoRenew(UUID playerId, boolean enabled);
    boolean isAutoRenew(UUID playerId);
    Collection<GunEligibilityRecord> findAutoRenewDue(Instant deadline);
    Optional<PaymentTransaction> findPayment(String operationKey);
    Collection<PaymentTransaction> findRecoverablePayments();
    PaymentTransaction preparePayment(String operationKey, UUID playerId, String kind, double amount, Instant now);
    /** Atomically moves a PREPARED or FAILED (retryable) operation to PROCESSING. */
    boolean claimPayment(String operationKey, Instant now);
    void updatePayment(String operationKey, PaymentTransaction.State state, String detail, Instant now);
    @Override void close();
}
