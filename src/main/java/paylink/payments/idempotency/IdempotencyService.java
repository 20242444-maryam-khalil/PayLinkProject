package paylink.payments.idempotency;

import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.payments.state.PaymentStatus;

@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repository;

    public IdempotencyService(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<IdempotencyRecordEntity> findExisting(String idempotencyKey, String requestHash) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        if (requestHash == null || requestHash.isBlank()) {
            throw new IllegalArgumentException("requestHash must not be blank");
        }
        Optional<IdempotencyRecordEntity> existing = repository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            IdempotencyRecordEntity record = existing.get();
            if (!record.getRequestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(
                    idempotencyKey,
                    "Idempotency-Key '" + idempotencyKey + "' was already used with a different request payload."
                );
            }
        }
        return existing;
    }

    @Transactional
    public IdempotencyRecordEntity store(String idempotencyKey,
                                         String requestHash,
                                         String paymentRef,
                                         PaymentStatus responseStatus,
                                         String responsePayload) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        if (requestHash == null || requestHash.isBlank()) {
            throw new IllegalArgumentException("requestHash must not be blank");
        }
        IdempotencyRecordEntity record = new IdempotencyRecordEntity(
            idempotencyKey, requestHash, paymentRef, responseStatus, responsePayload
        );
        try {
            return repository.saveAndFlush(record);
        } catch (DataIntegrityViolationException ex) {
            return findExisting(idempotencyKey, requestHash)
                .orElseThrow(() -> ex);
        }
    }
}
