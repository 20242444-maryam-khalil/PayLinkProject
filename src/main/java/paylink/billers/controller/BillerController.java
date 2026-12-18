package paylink.billers.controller;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import paylink.fees.strategy.FeeStrategyResolver;

@RestController
@RequestMapping("/api/billers")
public class BillerController {

  public record BillerCatalogItem(
      String billerCode,
      String name,
      String protocol,
      String apiVersion,
      String requiredField,
      BigDecimal minAmount,
      BigDecimal maxAmount,
      String feePolicyCode,
      boolean active) {}

  public record InquiryResponse(
      String billerCode,
      String subscriberRef,
      BigDecimal billAmount,
      BigDecimal feeAmount,
      BigDecimal totalAmount,
      String currency) {}

  private final FeeStrategyResolver feeStrategyResolver;
  private final Map<String, BillerCatalogItem> catalog = new ConcurrentHashMap<>();

  public BillerController(FeeStrategyResolver feeStrategyResolver) {
    this.feeStrategyResolver = feeStrategyResolver;
    catalog.put(
        "ELECTRO_CO",
        new BillerCatalogItem(
            "ELECTRO_CO",
            "ElectroCo",
            "REST_JSON",
            "v2",
            "meterNumber",
            bd("5.0000"),
            bd("10000.0000"),
            "ELECTRO_FLAT",
            true));
    catalog.put(
        "AQUA_CO",
        new BillerCatalogItem(
            "AQUA_CO",
            "AquaCo",
            "SOAP_XML",
            "v1",
            "accountNumber",
            bd("5.0000"),
            bd("10000.0000"),
            "AQUA_FLAT",
            true));
    catalog.put(
        "TOPUP_NET",
        new BillerCatalogItem(
            "TOPUP_NET",
            "TopUpNet",
            "REST_ASYNC",
            "v1",
            "phoneNumber",
            bd("5.0000"),
            bd("10000.0000"),
            "TOPUP_PCT",
            true));
  }

  @GetMapping
  public ResponseEntity<List<BillerCatalogItem>> list() {
    return ResponseEntity.ok(List.copyOf(catalog.values()));
  }

  @PostMapping
  public ResponseEntity<BillerCatalogItem> upsert(@RequestBody BillerCatalogItem item) {
    catalog.put(item.billerCode().toUpperCase(), item);
    return ResponseEntity.ok(item);
  }

  @PatchMapping("/{billerCode}/disable")
  public ResponseEntity<BillerCatalogItem> disable(@PathVariable String billerCode) {
    BillerCatalogItem existing = catalog.get(billerCode.toUpperCase());
    if (existing == null) return ResponseEntity.notFound().build();
    BillerCatalogItem updated =
        new BillerCatalogItem(
            existing.billerCode(),
            existing.name(),
            existing.protocol(),
            existing.apiVersion(),
            existing.requiredField(),
            existing.minAmount(),
            existing.maxAmount(),
            existing.feePolicyCode(),
            false);
    catalog.put(updated.billerCode(), updated);
    return ResponseEntity.ok(updated);
  }

  @GetMapping("/{billerCode}/inquiry")
  public ResponseEntity<InquiryResponse> inquiry(
      @PathVariable String billerCode,
      @RequestParam String subscriberRef,
      @RequestParam BigDecimal amount) {
    BillerCatalogItem item = catalog.get(billerCode.toUpperCase());
    String policy = item != null ? item.feePolicyCode() : "ELECTRO_FLAT";
    BigDecimal fee = feeStrategyResolver.calculateForPolicy(policy, amount);
    return ResponseEntity.ok(
        new InquiryResponse(billerCode, subscriberRef, amount, fee, amount.add(fee), "EGP"));
  }

  private static BigDecimal bd(String v) {
    return new BigDecimal(v);
  }
}
