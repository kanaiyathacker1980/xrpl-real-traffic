package realtraffic;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class Main {
  public static void main(String[] args) throws Exception {
    Map<String, String> o = new HashMap<>(Map.of("url", "http://127.0.0.1:5005/", "profile", "profile.json", "count", "5000",
        "per-ledger", "500", "accounts", "200", "threads", "8", "seed", "1", "mix", "real", "container", ""));
    for (int i = 0; i < args.length; i += 2) {
      String k = args[i].replaceFirst("^--", "");
      if (!o.containsKey(k) || i + 1 == args.length) {
        System.err.println("options: --" + String.join(" --", new TreeMap<>(o).keySet()) + "  (each takes a value)");
        System.exit(2);
      }
      o.put(k, args[i + 1]);
    }
    int count = Integer.parseInt(o.get("count"));
    int perLedger = Integer.parseInt(o.get("per-ledger"));
    long seed = Long.parseLong(o.get("seed"));

    Map<String, Long> profile = new LinkedHashMap<>();
    if (o.get("mix").equals("real")) {
      Node.JSON.readTree(Path.of(o.get("profile")).toFile()).path("specs").properties()
          .forEach(e -> profile.put(e.getKey(), e.getValue().asLong()));
    } else if (o.get("mix").equals("payments")) {
      profile.put("Payment|tesSUCCESS|xrp", 1L);
    } else {
      throw new IllegalArgumentException("--mix is real or payments");
    }
    Mix mix = Mix.of(profile, count, seed);

    Node node = new Node(o.get("url"));
    int networkId = node.privateNetworkId();
    try (Sender sender = new Sender(node, Integer.parseInt(o.get("threads")))) {
      World world = new World(node, sender, networkId, seed);
      System.out.println("setting up accounts, order books and tickets ...");
      world.prepare(mix.specs(), Integer.parseInt(o.get("accounts")));

      List<Node.Signed> txs = new ArrayList<>();
      Map<String, Spec> planned = new HashMap<>();
      for (Spec s : mix.specs()) {
        Node.Signed tx = world.build(s);
        txs.add(tx);
        planned.put(hash(tx.blob()), s);
      }

      System.out.printf("sending %,d transactions, %,d a ledger ...%n", count, perLedger);
      Report report = new Report(planned);
      double cpu = cpuSeconds(o.get("container"));
      long sendNanos = 0;
      long closeNanos = 0;
      List<Long> ledgers = new ArrayList<>();
      for (int i = 0; i < count; i += perLedger) {
        long t0 = System.nanoTime();
        sender.send(txs.subList(i, Math.min(count, i + perLedger)));
        long t1 = System.nanoTime();
        ledgers.add(node.closeLedger());
        sendNanos += t1 - t0;
        closeNanos += System.nanoTime() - t1;
      }
      cpu = cpuSeconds(o.get("container")) - cpu;
      for (long l : ledgers) report.add(node.transactions(l));

      boolean good = report.print(mix);
      System.out.printf("%nsending took %.1f s, closing %d ledgers took %.1f s (%.3f ms a transaction)%n", sendNanos / 1e9,
          ledgers.size(), closeNanos / 1e9, closeNanos / 1e6 / count);
      if (!o.get("container").isEmpty()) System.out.printf("node CPU: %.3f ms a transaction%n", cpu * 1000 / count);
      if (!good) System.exit(1);
    }
  }

  /** CPU time the node's container has used so far, or 0 when no container is named. */
  private static double cpuSeconds(String container) throws IOException, InterruptedException {
    if (container.isEmpty()) return 0;
    Process p = new ProcessBuilder("docker", "exec", container, "cat", "/sys/fs/cgroup/cpu.stat").redirectErrorStream(true).start();
    String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (p.waitFor() != 0 || !out.startsWith("usage_usec ")) throw new IllegalStateException("cannot read CPU time: " + out);
    return Long.parseLong(out.lines().findFirst().orElseThrow().substring(11)) / 1e6;
  }

  static String hash(String blob) {
    try {
      MessageDigest d = MessageDigest.getInstance("SHA-512");
      d.update(new byte[] {'T', 'X', 'N', 0});
      return HexFormat.of().withUpperCase().formatHex(Arrays.copyOf(d.digest(HexFormat.of().parseHex(blob)), 32));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
