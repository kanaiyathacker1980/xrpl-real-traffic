package realtraffic;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Compares what landed in the ledgers with what was planned, one transaction at a time. */
final class Report {
  private final Map<String, Spec> planned;
  private final Map<String, String> landed = new HashMap<>();
  private final Map<String, Integer> inner = new HashMap<>();
  private int strangers;

  Report(Map<String, Spec> planned) {
    this.planned = planned;
  }

  void add(JsonNode transactions) {
    for (JsonNode t : transactions) {
      JsonNode meta = t.has("metaData") ? t.path("metaData") : t.path("meta");
      String hash = t.path("hash").asText();
      if (meta.has("ParentBatchID")) inner.merge(meta.path("ParentBatchID").asText(), 1, Integer::sum);
      else if (planned.containsKey(hash)) landed.put(hash, meta.path("TransactionResult").asText());
      else strangers++;
    }
  }

  /** Prints the comparison. True when every planned transaction landed and ended as planned. */
  boolean print(Mix mix) {
    Map<String, int[]> rows = new HashMap<>();
    Map<String, Integer> wrong = new TreeMap<>();
    int[] batches = new int[2];
    planned.forEach((hash, s) -> {
      int[] row = rows.computeIfAbsent(s.type(), k -> new int[2]);
      row[0]++;
      String result = landed.get(hash);
      if (result == null) {
        wrong.merge(line(s) + " -> did not land", 1, Integer::sum);
        return;
      }
      row[1]++;
      int applied = inner.getOrDefault(hash, 0);
      if (s.type().equals("Batch")) {
        batches[0]++;
        if (applied == 0) batches[1]++;
      }
      boolean same = result.equals(s.result()) && (!s.type().equals("Batch") || s.applied() == applied > 0);
      if (!same) wrong.merge(line(s) + " -> " + result + (s.type().equals("Batch") ? ", " + applied + " inner applied" : ""), 1, Integer::sum);
    });
    int n = planned.size();
    System.out.printf("%n%-22s %9s %9s %8s%n", "type", "planned", "landed", "share");
    rows.entrySet().stream().sorted(Comparator.comparingInt(e -> -e.getValue()[0])).forEach(e ->
        System.out.printf("%-22s %,9d %,9d %7.1f%%%n", e.getKey(), e.getValue()[0], e.getValue()[1], 100.0 * e.getValue()[1] / n));
    if (batches[0] > 0) System.out.printf("batches that changed nothing: %,d of %,d%n", batches[1], batches[0]);
    System.out.printf("profile covered: %.1f%%%n", 100 * mix.coverage());
    mix.unsupported().entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(8)
        .forEach(e -> System.out.println("  not built: " + e.getValue() + " x " + e.getKey()));
    if (strangers > 0) System.out.println("transactions this run did not send: " + strangers);
    int bad = wrong.values().stream().mapToInt(Integer::intValue).sum();
    System.out.printf("ended as planned: %,d of %,d%n", n - bad, n);
    wrong.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(25)
        .forEach(e -> System.out.println("  " + e.getValue() + " x " + e.getKey()));
    return bad == 0;
  }

  private static String line(Spec s) {
    return s.type() + "|" + s.result() + (s.parts().isEmpty() ? "" : "|" + String.join("|", s.parts()));
  }
}
