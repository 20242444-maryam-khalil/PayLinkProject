package paylink.wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;
import paylink.wallet.service.WalletHoldAndCommissionService;
import paylink.wallet.service.WalletOperationResult;

@ExtendWith(MockitoExtension.class)
class WalletHoldAndCommissionTest {

  @Mock private WalletRepository walletRepository;

  @Mock private TransactionRepository transactionRepository;

  @Mock private LedgerEntryRepository ledgerEntryRepository;

  @Test
  void secondHoldExceedingRemainingAvailableBalanceFailsWithoutOverdrawing() {
    WalletEntity wallet = new WalletEntity();
    wallet.setWalletCode("WAL-2001");
    wallet.setCurrency("EGP");
    wallet.setAvailableBalance(new BigDecimal("100.0000"));
    wallet.setPendingBalance(BigDecimal.ZERO);
    wallet.setStatus("ACTIVE");

    when(walletRepository.findByWalletCodeForUpdate("WAL-2001")).thenReturn(Optional.of(wallet));
    when(transactionRepository.save(any(TransactionEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(ledgerEntryRepository.save(any(LedgerEntryEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    WalletHoldAndCommissionService service =
        new WalletHoldAndCommissionService(
            walletRepository, transactionRepository, ledgerEntryRepository);

    WalletOperationResult firstHold =
        service.holdFunds("WAL-2001", new BigDecimal("70.0000"), "HOLD-1");
    assertEquals(0, new BigDecimal("30.0000").compareTo(firstHold.availableBalance()));
    assertEquals(0, new BigDecimal("70.0000").compareTo(firstHold.pendingBalance()));

    assertThrows(
        IllegalStateException.class,
        () -> service.holdFunds("WAL-2001", new BigDecimal("50.0000"), "HOLD-2"));

    assertEquals(0, new BigDecimal("30.0000").compareTo(wallet.getAvailableBalance()));
    assertEquals(0, new BigDecimal("70.0000").compareTo(wallet.getPendingBalance()));
  }

  @Test
  void captureCreditedFortyPercentAgentCommissionFromFee() {
    WalletEntity payerWallet = new WalletEntity();
    payerWallet.setWalletCode("WAL-PAYER");
    payerWallet.setCurrency("EGP");
    payerWallet.setAvailableBalance(BigDecimal.ZERO);
    payerWallet.setPendingBalance(new BigDecimal("200.0000"));
    payerWallet.setStatus("ACTIVE");

    WalletEntity agentWallet = new WalletEntity();
    agentWallet.setWalletCode("WAL-AGENT");
    agentWallet.setCurrency("EGP");
    agentWallet.setAvailableBalance(new BigDecimal("10.0000"));
    agentWallet.setPendingBalance(BigDecimal.ZERO);
    agentWallet.setStatus("ACTIVE");

    when(walletRepository.findByWalletCodeForUpdate("WAL-PAYER"))
        .thenReturn(Optional.of(payerWallet));
    when(walletRepository.findByWalletCodeForUpdate("WAL-AGENT"))
        .thenReturn(Optional.of(agentWallet));
    when(transactionRepository.save(any(TransactionEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(ledgerEntryRepository.save(any(LedgerEntryEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    WalletHoldAndCommissionService service =
        new WalletHoldAndCommissionService(
            walletRepository, transactionRepository, ledgerEntryRepository);

    service.captureHoldWithAgentCommission(
        "WAL-PAYER", "WAL-AGENT", new BigDecimal("200.0000"), new BigDecimal("10.0000"), "CAP-1");

    assertEquals(0, BigDecimal.ZERO.compareTo(payerWallet.getPendingBalance()));
    assertEquals(0, new BigDecimal("14.0000").compareTo(agentWallet.getAvailableBalance()));
  }

  @Test
  void releaseHoldMovesPendingBalanceBackToAvailable() {
    WalletEntity wallet = new WalletEntity();
    wallet.setWalletCode("WAL-3001");
    wallet.setCurrency("EGP");
    wallet.setAvailableBalance(new BigDecimal("20.0000"));
    wallet.setPendingBalance(new BigDecimal("80.0000"));
    wallet.setStatus("ACTIVE");

    when(walletRepository.findByWalletCodeForUpdate("WAL-3001")).thenReturn(Optional.of(wallet));
    when(transactionRepository.save(any(TransactionEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(ledgerEntryRepository.save(any(LedgerEntryEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    WalletHoldAndCommissionService service =
        new WalletHoldAndCommissionService(
            walletRepository, transactionRepository, ledgerEntryRepository);

    WalletOperationResult result =
        service.releaseHold("WAL-3001", new BigDecimal("50.0000"), "REL-1");

    assertEquals(0, new BigDecimal("70.0000").compareTo(result.availableBalance()));
    assertEquals(0, new BigDecimal("30.0000").compareTo(result.pendingBalance()));
  }

  @Test
  void releaseHoldExceedingPendingBalanceThrows() {
    WalletEntity wallet = new WalletEntity();
    wallet.setWalletCode("WAL-3002");
    wallet.setCurrency("EGP");
    wallet.setAvailableBalance(new BigDecimal("20.0000"));
    wallet.setPendingBalance(new BigDecimal("25.0000"));
    wallet.setStatus("ACTIVE");

    when(walletRepository.findByWalletCodeForUpdate("WAL-3002")).thenReturn(Optional.of(wallet));

    WalletHoldAndCommissionService service =
        new WalletHoldAndCommissionService(
            walletRepository, transactionRepository, ledgerEntryRepository);

    assertThrows(
        IllegalStateException.class,
        () -> service.releaseHold("WAL-3002", new BigDecimal("30.0000"), "REL-2"));
  }

  @Test
  void holdFundsRejectsZeroOrNegativeAmountAndInactiveWallet() {
    WalletHoldAndCommissionService service =
        new WalletHoldAndCommissionService(
            walletRepository, transactionRepository, ledgerEntryRepository);

    assertThrows(
        IllegalArgumentException.class,
        () -> service.holdFunds("WAL-4001", BigDecimal.ZERO, "HOLD-ZERO"));

    WalletEntity inactiveWallet = new WalletEntity();
    inactiveWallet.setWalletCode("WAL-4001");
    inactiveWallet.setStatus("FROZEN");
    when(walletRepository.findByWalletCodeForUpdate("WAL-4001"))
        .thenReturn(Optional.of(inactiveWallet));

    assertThrows(
        IllegalStateException.class,
        () -> service.holdFunds("WAL-4001", new BigDecimal("10.0000"), "HOLD-FROZEN"));
  }

  @Test
  void captureHoldWithoutFeeOrAgentSkipsCommission() {
    WalletEntity payerWallet = new WalletEntity();
    payerWallet.setWalletCode("WAL-PAYER-2");
    payerWallet.setCurrency("EGP");
    payerWallet.setAvailableBalance(BigDecimal.ZERO);
    payerWallet.setPendingBalance(new BigDecimal("100.0000"));
    payerWallet.setStatus("ACTIVE");

    when(walletRepository.findByWalletCodeForUpdate("WAL-PAYER-2"))
        .thenReturn(Optional.of(payerWallet));
    when(transactionRepository.save(any(TransactionEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    WalletHoldAndCommissionService service =
        new WalletHoldAndCommissionService(
            walletRepository, transactionRepository, ledgerEntryRepository);

    WalletOperationResult result =
        service.captureHoldWithAgentCommission(
            "WAL-PAYER-2", null, new BigDecimal("100.0000"), null, "CAP-2");

    assertEquals(0, BigDecimal.ZERO.compareTo(result.pendingBalance()));
  }
}
