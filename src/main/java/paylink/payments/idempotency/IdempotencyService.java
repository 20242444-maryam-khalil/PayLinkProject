package paylink.payments.idempotency;

import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import paylink.payments.state.PaymentStatus;

@Service
public class IdempotencyService {

  public static final String IN_PROGRESS_PAYLOAD = "IN_PROGRESS";

  private final IdempotencyRecordRepository repository;

  public IdempotencyService(IdempotencyRecordRepository repository) {
    this.repository = repository;
  }

  /**
   * Atomically reserves an idempotency key before any side effects.
   *
   * <ul>
   *   <li>If the key is new: inserts an IN_PROGRESS reservation and returns {@link
   *       ReservationResult#acquired()}.
   *   <li>If the key exists with a different requestHash: throws {@link
   *       IdempotencyConflictException} (409).
   *   <li>If the key exists and is still IN_PROGRESS: throws {@link IdempotencyConflictException}
   *       (409) so two concurrent requests never both proceed.
   *   <li>If the key exists and is completed: returns {@link
   *       ReservationResult#replay(IdempotencyRecordEntity)}.
   * </ul>
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public ReservationResult reserveOrReplay(
      String idempotencyKey, String requestHash, String paymentRef) {
    requireNonBlank(idempotencyKey, "idempotencyKey");
    requireNonBlank(requestHash, "requestHash");
    requireNonBlank(paymentRef, "paymentRef");

    Optional<IdempotencyRecordEntity> existing = repository.findByIdempotencyKey(idempotencyKey);
    if (existing.isPresent()) {
      return handleExisting(existing.get(), idempotencyKey, requestHash);
    }

    IdempotencyRecordEntity reservation =
        new IdempotencyRecordEntity(
            idempotencyKey, requestHash, paymentRef, PaymentStatus.INITIATED, IN_PROGRESS_PAYLOAD);
    try {
      repository.saveAndFlush(reservation);
      return ReservationResult.acquired();
    } catch (DataIntegrityViolationException ex) {
      // Lost the race to a concurrent request inserting the same key
      IdempotencyRecordEntity winner =
          repository.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> ex);
      return handleExisting(winner, idempotencyKey, requestHash);
    }
  }

  /** Updates the in-progress reservation with the final payment outcome and payload. */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public IdempotencyRecordEntity complete(
      String idempotencyKey,
      String requestHash,
      String paymentRef,
      PaymentStatus responseStatus,
      String responsePayload) {
    requireNonBlank(idempotencyKey, "idempotencyKey");
    requireNonBlank(requestHash, "requestHash");

    IdempotencyRecordEntity record =
        repository
            .findByIdempotencyKey(idempotencyKey)
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "No idempotency reservation found for key: " + idempotencyKey));

    if (!record.getRequestHash().equals(requestHash)) {
      throw new IdempotencyConflictException(
          idempotencyKey,
          "Idempotency-Key '"
              + idempotencyKey
              + "' was already used with a different request payload.");
    }

    record.setPaymentRef(paymentRef);
    record.setResponseStatus(responseStatus);
    record.setResponsePayload(responsePayload);
    return repository.saveAndFlush(record);
  }

  @Transactional(readOnly = true)
  public Optional<IdempotencyRecordEntity> findExisting(String idempotencyKey, String requestHash) {
    requireNonBlank(idempotencyKey, "idempotencyKey");
    requireNonBlank(requestHash, "requestHash");

    Optional<IdempotencyRecordEntity> existing = repository.findByIdempotencyKey(idempotencyKey);
    if (existing.isPresent()) {
      IdempotencyRecordEntity record = existing.get();
      if (!record.getRequestHash().equals(requestHash)) {
        throw new IdempotencyConflictException(
            idempotencyKey,
            "Idempotency-Key '"
                + idempotencyKey
                + "' was already used with a different request payload.");
      }
    }
    return existing;
  }

  @Transactional
  public IdempotencyRecordEntity store(
      String idempotencyKey,
      String requestHash,
      String paymentRef,
      PaymentStatus responseStatus,
      String responsePayload) {
    requireNonBlank(idempotencyKey, "idempotencyKey");
    requireNonBlank(requestHash, "requestHash");

    IdempotencyRecordEntity record =
        new IdempotencyRecordEntity(
            idempotencyKey, requestHash, paymentRef, responseStatus, responsePayload);
    try {
      return repository.saveAndFlush(record);
    } catch (DataIntegrityViolationException ex) {
      return findExisting(idempotencyKey, requestHash).orElseThrow(() -> ex);
    }
  }

  private ReservationResult handleExisting(
      IdempotencyRecordEntity record, String idempotencyKey, String requestHash) {
    if (!record.getRequestHash().equals(requestHash)) {
      throw new IdempotencyConflictException(
          idempotencyKey,
          "Idempotency-Key '"
              + idempotencyKey
              + "' was already used with a different request payload.");
    }
    if (IN_PROGRESS_PAYLOAD.equals(record.getResponsePayload())
        && record.getResponseStatus() == PaymentStatus.INITIATED) {
      throw new IdempotencyConflictException(
          idempotencyKey,
          "A request with Idempotency-Key '" + idempotencyKey + "' is already in progress.");
    }
    return ReservationResult.replay(record);
  }

  private void requireNonBlank(String value, String fieldName) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
  }

  public record ReservationResult(boolean reserved, IdempotencyRecordEntity existingRecord) {
    public static ReservationResult acquired() {
      return new ReservationResult(true, null);
    }

    public static ReservationResult replay(IdempotencyRecordEntity record) {
      return new ReservationResult(false, record);
    }
  }
}
