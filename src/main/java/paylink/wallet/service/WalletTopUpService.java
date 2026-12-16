package paylink.wallet.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;

@Service
public class WalletTopUpService {

    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    public WalletTopUpService(
            WalletRepository walletRepository,
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository) {
        this.walletRepository = walletRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    @Transactional
    public WalletOperationResult topUp(String walletCode, BigDecimal amount, String transactionRef) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Top-up amount must be greater than zero");
        }

        WalletEntity wallet = walletRepository
                .findByWalletCodeForUpdate(walletCode)
                .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + walletCode));

        if (!"ACTIVE".equals(wallet.getStatus())) {
            throw new IllegalStateException("Wallet is not ACTIVE: " + walletCode);
        }

        BigDecimal scaledAmount = amount.setScale(4, RoundingMode.HALF_UP);
        BigDecimal newAvailable = wallet.getAvailableBalance().add(scaledAmount);
        wallet.setAvailableBalance(newAvailable);
        walletRepository.save(wallet);

        TransactionEntity tx = new TransactionEntity();
        tx.setTransactionRef(transactionRef);
        tx.setTxType("TOP_UP");
        tx.setStatus("POSTED");
        tx.setCurrency(wallet.getCurrency());
        tx.setAmount(scaledAmount);
        tx.setFeeAmount(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP));
        tx.setDescription("Wallet top-up for " + walletCode);
        tx.setCompletedAt(OffsetDateTime.now());
        TransactionEntity savedTx = transactionRepository.save(tx);

        LedgerEntryEntity entry = new LedgerEntryEntity();
        entry.setTransaction(savedTx);
        entry.setWallet(wallet);
        entry.setEntryType("CREDIT");
        entry.setAmount(scaledAmount);
        entry.setBalanceAfter(newAvailable);
        entry.setCurrency(wallet.getCurrency());
        ledgerEntryRepository.save(entry);

        return new WalletOperationResult(
                wallet.getWalletCode(),
                savedTx.getTransactionRef(),
                wallet.getAvailableBalance(),
                wallet.getPendingBalance(),
                newAvailable);
    }
}