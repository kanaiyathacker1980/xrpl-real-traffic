package realtraffic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** A list of transactions to send whose shapes have the same shares as the profile. */
record Mix(List<Spec> specs, Map<String, Long> unsupported, double coverage) {

  static Mix of(Map<String, Long> profile, int count, long seed) {
    Map<String, Long> good = new LinkedHashMap<>();
    Map<String, Long> bad = new LinkedHashMap<>();
    profile.forEach((k, v) -> (Spec.parse(k).supported() ? good : bad).put(k, v));
    long total = good.values().stream().mapToLong(Long::longValue).sum();
    long missed = bad.values().stream().mapToLong(Long::longValue).sum();
    if (total == 0) throw new IllegalArgumentException("the profile has no transaction shape this tool can build");

    // Largest remainder: every shape gets its whole part, then the biggest leftovers fill the gap.
    record Share(String key, long whole, long rest) {}
    List<Share> shares = new ArrayList<>();
    good.forEach((k, v) -> shares.add(new Share(k, v * count / total, v * count % total)));
    long left = count - shares.stream().mapToLong(Share::whole).sum();
    shares.sort(Comparator.comparingLong(Share::rest).reversed());
    List<Spec> out = new ArrayList<>(count);
    for (int i = 0; i < shares.size(); i++) {
      long n = shares.get(i).whole() + (i < left ? 1 : 0);
      out.addAll(Collections.nCopies((int) n, Spec.parse(shares.get(i).key())));
    }
    Collections.shuffle(out, new Random(seed));
    return new Mix(out, bad, (double) total / (total + missed));
  }
}
