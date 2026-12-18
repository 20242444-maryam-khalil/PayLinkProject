package paylink.ledger.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import paylink.ledger.entity.LedgerEntryEntity;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntryEntity, Long> {
  List<LedgerEntryEntity> findByWalletIdOrderByCreatedAtAscIdAsc(Long walletId);

  List<LedgerEntryEntity> findByTransactionIdOrderByCreatedAtAsc(Long transactionId);
}
