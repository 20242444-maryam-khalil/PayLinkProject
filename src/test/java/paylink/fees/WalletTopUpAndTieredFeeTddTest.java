package paylink.fees;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import paylink.fees.entity.FeePolicyEntity;
import paylink.fees.entity.FeeTierEntity;
import paylink.fees.strategy.FeeCalculationRequest;
import paylink.fees.strategy.FeeStrategy;
import paylink.fees.strategy.TieredFeeStrategy;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;
import paylink.wallet.service.WalletOperationResult;
import paylink.wallet.service.WalletTopUpService;

@ExtendWith(MockitoExtension.class)
class WalletTopUpAndTieredFeeTddTest {

    @Mock
    private WalletRepository walletRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Test
    void tieredFeeStrategyCalculatesExpectedFeeForInternetBrackets() {
        FeePolicyEntity policy = new FeePolicyEntity();
        policy.setPolicyCode("INTERNET_TIERED");
        policy.setStrategyType("TIERED");
        policy.setCurrency("EGP");
        policy.setActive(true);

        FeeTierEntity lowTier = new FeeTierEntity();
        lowTier.setMinAmount(new BigDecimal("0.0000"));
        lowTier.setMaxAmount(new BigDecimal("200.0000"));
        lowTier.setFlatFee(new BigDecimal("2.0000"));
        lowTier.setPriority(1);

        FeeTierEntity highTier = new FeeTierEntity();
        highTier.setMinAmount(new BigDecimal("200.0001"));
        highTier.setMaxAmount(null);
        highTier.setFlatFee(new BigDecimal("4.0000"));
        highTier.setPriority(2);

        policy.getTiers().add(lowTier);
        policy.getTiers().add(highTier);

        FeeStrategy strategy = new TieredFeeStrategy();

        BigDecimal feeAt150 = strategy.calculateFee(
                new FeeCalculationRequest(new BigDecimal("150.0000"), "EGP", policy, OffsetDateTime.now()));
        BigDecimal feeAt350 = strategy.calculateFee(
                new FeeCalculationRequest(new BigDecimal("350.0000"), "EGP", policy, OffsetDateTime.now()));

        assertEquals(0, new BigDecimal("2.0000").compareTo(feeAt150));
        assertEquals(0, new BigDecimal("4.0000").compareTo(feeAt350));
    }

    @Test
    void walletTopUpCreatesImmutableLedgerEntryAndUpdatesBalance() {
        WalletEntity wallet = new WalletEntity();
        wallet.setWalletCode("WAL-1001");
        wallet.setCurrency("EGP");
        wallet.setAvailableBalance(new BigDecimal("100.0000"));
        wallet.setPendingBalance(BigDecimal.ZERO);
        wallet.setStatus("ACTIVE");

        when(walletRepository.findByWalletCodeForUpdate("WAL-1001")).thenReturn(Optional.of(wallet));
        when(transactionRepository.save(any(TransactionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerEntryRepository.save(any(LedgerEntryEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WalletTopUpService service = new WalletTopUpService(walletRepository, transactionRepository,
                ledgerEntryRepository);

        WalletOperationResult result = service.topUp("WAL-1001", new BigDecimal("500.0000"), "TOPUP-REF-1");

        assertNotNull(result);
        assertEquals(0, new BigDecimal("600.0000").compareTo(result.availableBalance()));
        assertEquals(0, new BigDecimal("600.0000").compareTo(result.balanceAfter()));
        verify(walletRepository).save(wallet);
        verify(ledgerEntryRepository).save(any(LedgerEntryEntity.class));
    }
}