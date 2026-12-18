package paylink.refunds.service;

import jakarta.persistence.EntityManager;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.accounts.entity.UserEntity;

@Component
public class JpaReviewerLookupAdapter implements RefundService.ReviewerLookupPort {

  private final EntityManager entityManager;

  public JpaReviewerLookupAdapter(EntityManager entityManager) {
    this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
  }

  @Override
  @Transactional(readOnly = true)
  public UserEntity findReviewer(String reviewerId) {
    if (reviewerId == null || reviewerId.isBlank()) {
      throw new IllegalArgumentException("reviewerId must not be blank");
    }

    try {
      Long id = Long.parseLong(reviewerId);
      UserEntity byId = entityManager.find(UserEntity.class, id);
      if (byId != null) {
        return byId;
      }
    } catch (NumberFormatException ignored) {
      // Not a numeric ID; fall back to externalRef or email lookup
    }

    return entityManager
        .createQuery(
            "SELECT u FROM UserEntity u WHERE u.externalRef = :ref OR u.email = :ref",
            UserEntity.class)
        .setParameter("ref", reviewerId)
        .getResultStream()
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Reviewer user not found: " + reviewerId));
  }
}
