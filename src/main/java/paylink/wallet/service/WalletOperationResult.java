package paylink.wallet.service;

import java.math.BigDecimal;

public record WalletOperationResult(
        String walletCode,
        String transactionRef,
        BigDecimal availableBalance,
        BigDecimal pendingBalance,
        BigDecimal balanceAfter) {
}