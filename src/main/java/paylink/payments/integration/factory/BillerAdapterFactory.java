package paylink.integrations.factory;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import paylink.integrations.adapter.BillerAdapter;

/**
 * Factory pattern: resolves the adapter for a biller code. Spring injects every BillerAdapter bean,
 * so a new biller is registered just by adding a new adapter class (hard case 8).
 */
@Component
public class BillerAdapterFactory {

  private final Map<String, BillerAdapter> adaptersByCode = new ConcurrentHashMap<>();

  public BillerAdapterFactory(List<BillerAdapter> adapters) {
    for (BillerAdapter adapter : adapters) {
      if (adapter.billerCode() != null) {
        adaptersByCode.put(normalize(adapter.billerCode()), adapter);
      }
    }
  }

  public Optional<BillerAdapter> findAdapter(String billerCode) {
    if (billerCode == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(adaptersByCode.get(normalize(billerCode)));
  }

  public BillerAdapter getAdapter(String billerCode) {
    return findAdapter(billerCode)
        .orElseThrow(() -> new IllegalArgumentException("Unsupported biller code: " + billerCode));
  }

  private static String normalize(String code) {
    return code.trim().toUpperCase(Locale.ROOT);
  }
}
