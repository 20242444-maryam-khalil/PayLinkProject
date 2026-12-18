package paylink.reconciliation.controller;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reconciliation")
public class ReconciliationController {

  public record SettlementRow(String paymentRef, String billerStatus) {}

  public record Discrepancy(
      String paymentRef, String paylinkStatus, String billerStatus, String reason) {}

  private final List<Discrepancy> discrepancies = new CopyOnWriteArrayList<>();

  @GetMapping("/discrepancies")
  public ResponseEntity<List<Discrepancy>> getDiscrepancies() {
    return ResponseEntity.ok(List.copyOf(discrepancies));
  }

  @PostMapping("/reconcile")
  public ResponseEntity<List<Discrepancy>> reconcile(
      @RequestBody List<SettlementRow> rows, @RequestParam Map<String, String> paylinkStatuses) {
    List<Discrepancy> found = new ArrayList<>();
    for (SettlementRow row : rows) {
      String local = paylinkStatuses.getOrDefault(row.paymentRef(), "UNKNOWN");
      if (!local.equalsIgnoreCase(row.billerStatus())) {
        Discrepancy d =
            new Discrepancy(
                row.paymentRef(),
                local,
                row.billerStatus(),
                "Mismatch between PayLink ("
                    + local
                    + ") and settlement file ("
                    + row.billerStatus()
                    + ")");
        found.add(d);
        discrepancies.add(d);
      }
    }
    return ResponseEntity.ok(found);
  }
}
