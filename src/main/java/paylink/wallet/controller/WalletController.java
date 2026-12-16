package paylink.wallet.controller;

import java.math.BigDecimal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import paylink.fees.strategy.FeeStrategyResolver;
import paylink.wallet.service.WalletHoldAndCommissionService;
import paylink.wallet.service.WalletOperationResult;
import paylink.wallet.service.WalletTopUpService;

@RestController
@RequestMapping("/api/wallets")
public class WalletController {

    public record AmountOperationRequest(BigDecimal amount, String transactionRef) {
    }

    public record CaptureHoldRequest(
            BigDecimal holdAmount,
            BigDecimal feeAmount,
            String agentWalletCode,
            String transactionRef) {
    }

    public record FeeQuoteResponse(String policyCode, BigDecimal amount, BigDecimal fee) {
    }

    private final WalletTopUpService walletTopUpService;
    private final WalletHoldAndCommissionService holdAndCommissionService;
    private final FeeStrategyResolver feeStrategyResolver;

    public WalletController(
            WalletTopUpService walletTopUpService,
            WalletHoldAndCommissionService holdAndCommissionService,
            FeeStrategyResolver feeStrategyResolver) {
        this.walletTopUpService = walletTopUpService;
        this.holdAndCommissionService = holdAndCommissionService;
        this.feeStrategyResolver = feeStrategyResolver;
    }

    @PostMapping("/{walletCode}/top-up")
    public ResponseEntity<WalletOperationResult> topUp(
            @PathVariable String walletCode, @RequestBody AmountOperationRequest request) {
        return ResponseEntity.ok(
                walletTopUpService.topUp(walletCode, request.amount(), request.transactionRef()));
    }

    @PostMapping("/{walletCode}/holds")
    public ResponseEntity<WalletOperationResult> hold(
            @PathVariable String walletCode, @RequestBody AmountOperationRequest request) {
        return ResponseEntity.ok(
                holdAndCommissionService.holdFunds(walletCode, request.amount(), request.transactionRef()));
    }

    @PostMapping("/{walletCode}/holds/capture")
    public ResponseEntity<WalletOperationResult> capture(
            @PathVariable String walletCode, @RequestBody CaptureHoldRequest request) {
        return ResponseEntity.ok(holdAndCommissionService.captureHoldWithAgentCommission(
                walletCode,
                request.agentWalletCode(),
                request.holdAmount(),
                request.feeAmount(),
                request.transactionRef()));
    }

    @PostMapping("/{walletCode}/holds/release")
    public ResponseEntity<WalletOperationResult> release(
            @PathVariable String walletCode, @RequestBody AmountOperationRequest request) {
        return ResponseEntity.ok(
                holdAndCommissionService.releaseHold(walletCode, request.amount(), request.transactionRef()));
    }

    @GetMapping("/fees/quote")
    public ResponseEntity<FeeQuoteResponse> quoteFee(
            @RequestParam String policyCode, @RequestParam BigDecimal amount) {
        BigDecimal fee = feeStrategyResolver.calculateForPolicy(policyCode, amount);
        return ResponseEntity.ok(new FeeQuoteResponse(policyCode, amount, fee));
    }
}