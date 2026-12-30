package realtraffic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * The accounts, order books, checks and NFTs on the private network, and the code that turns a shape into a signed
 * transaction. Tokens AAA and BBB trade against XRP and each other at about 1 to 1. DDD has no offers and nobody holds
 * it, so anything that needs it fails the way an empty market fails.
 */
final class World {
  private static final String GENESIS = "rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh";
  private static final String GENESIS_SECRET = "snoPBrXtMeMyMHUVTgbuqAfg1SUTb";
  private static final int PARTIAL = 0x20000;
  private static final int INNER = 0x40000000;
  private static final int REUSED_TICKETS = 8;

  private record Trader(Wallet wallet, Deque<Long> offers) {}

  private record Bot(Wallet wallet, List<Long> reused, Deque<Long> fresh, String reusedCheck, Deque<String> checks) {}

  private record Owned(Trader trader, String id) {}

  private final Node node;
  private final Sender sender;
  private final int networkId;
  private final Random random;
  private final Wallet bank = new Wallet();
  private final Wallet issuer = new Wallet();
  private final List<Trader> traders = new ArrayList<>();
  private final List<Wallet> racers = new ArrayList<>();
  private final List<Bot> bots = new ArrayList<>();
  private final Deque<Bot> oneOff = new ArrayDeque<>();
  private final List<String[]> nfts = new ArrayList<>();
  private final Deque<Owned> goodChecks = new ArrayDeque<>();
  private final Deque<Owned> emptyChecks = new ArrayDeque<>();
  private final Deque<Owned> nftOffers = new ArrayDeque<>();
  private int turn;
  private int botTurn;

  World(Node node, Sender sender, int networkId, long seed) {
    this.node = node;
    this.sender = sender;
    this.networkId = networkId;
    this.random = new Random(seed);
  }

  // ---- setup ----

  void prepare(List<Spec> specs, int accounts) {
    for (int i = 0; i < accounts; i++) traders.add(new Trader(new Wallet(), new ArrayDeque<>()));
    int botCount = Math.max(10, accounts / 5);
    for (int i = 0; i < botCount; i++) {
      racers.add(new Wallet());
      bots.add(new Bot(new Wallet(), new ArrayList<>(), new ArrayDeque<>(), null, new ArrayDeque<>()));
    }
    List<Bot> spares = IntStream.range(0, (int) specs.stream().filter(World::movesSequence).count())
        .mapToObj(i -> new Bot(new Wallet(), new ArrayList<>(), new ArrayDeque<>(), null, new ArrayDeque<>())).toList();
    List<Wallet> makers = IntStream.range(0, 4).mapToObj(i -> new Wallet()).toList();

    ObjectNode first = Node.JSON.createObjectNode().put("secret", GENESIS_SECRET);
    first.set("tx_json", base("Payment", GENESIS).put("Destination", bank.address).put("Amount", xrp(50_000_000_000L)));
    String code = node.call("submit", first).path("engine_result").asText();
    if (!code.equals("tesSUCCESS")) throw new IllegalStateException("cannot fund from the genesis account: " + code);
    close();
    load(List.of(bank));

    List<Wallet> everyone = new ArrayList<>(List.of(issuer));
    everyone.addAll(makers);
    traders.forEach(t -> everyone.add(t.wallet));
    bots.forEach(b -> everyone.add(b.wallet));
    spares.forEach(b -> everyone.add(b.wallet));
    everyone.addAll(racers);
    List<Node.Signed> txs = new ArrayList<>();
    for (Wallet w : everyone) {
      txs.add(send(bank, base("Payment", bank.address).put("Destination", w.address)
          .put("Amount", xrp(makers.contains(w) ? 1_000_000_000L : 100_000L))));
    }
    run(txs);
    load(everyone);
    txs.add(send(issuer, base("AccountSet", issuer.address).put("SetFlag", 8)));
    run(txs);

    List<Wallet> holders = everyone.subList(1, everyone.size());
    for (Wallet w : holders) {
      for (String c : List.of("AAA", "BBB", "DDD")) {
        ObjectNode t = base("TrustSet", w.address);
        t.set("LimitAmount", token(c, "10000000000"));
        txs.add(send(w, t));
      }
    }
    run(txs);
    for (Wallet w : holders) {
      for (String c : List.of("AAA", "BBB")) {
        ObjectNode t = base("Payment", issuer.address).put("Destination", w.address);
        t.set("Amount", token(c, makers.contains(w) ? "1000000000" : "100000"));
        txs.add(send(issuer, t));
      }
    }
    run(txs);

    for (Wallet m : makers) {
      for (int level = 0; level < 10; level++) {
        double pays = 1.005 + level * 0.002;
        for (String[] pair : new String[][] {{"XRP", "AAA"}, {"XRP", "BBB"}, {"AAA", "BBB"}}) {
          txs.add(send(m, offer(m.address, pair[0], 100_000, pair[1], 100_000 * pays)));
          txs.add(send(m, offer(m.address, pair[1], 100_000, pair[0], 100_000 * pays)));
        }
      }
    }
    for (Trader t : traders) for (int i = 0; i < 4; i++) txs.add(resting(t, 0, null));
    run(txs);
    prepareStock(specs, spares);
  }

  /**
   * A ticket created inside a batch moves the account's sequence only when the ledger closes, so the number this tool
   * would use next is no longer right. Such a batch gets an account that is used once.
   */
  private static boolean movesSequence(Spec s) {
    return s.type().equals("Batch") && s.applied() && s.inner().contains("TicketCreate");
  }

  /** Checks, tickets and NFT offers that the mix will use up. */
  private void prepareStock(List<Spec> specs, List<Bot> spares) {
    List<Node.Signed> txs = new ArrayList<>();
    int spare = 0;
    for (Spec s : specs) {
      if (!movesSequence(s)) continue;
      oneOff.add(stock(spares.get(spare++), s.inner().size(), Collections.frequency(s.inner(), "CheckCash"), txs));
    }
    List<Spec> batches = specs.stream().filter(s -> s.type().equals("Batch") && !movesSequence(s)).toList();
    if (!batches.isEmpty()) {
      // Bots are handed out in turn, so walk the batches in the same order to see what each bot will use up.
      long[] tickets = new long[bots.size()];
      long[] checks = new long[bots.size()];
      for (int i = 0; i < batches.size(); i++) {
        if (!batches.get(i).applied()) continue;
        tickets[i % bots.size()] += batches.get(i).inner().size();
        checks[i % bots.size()] += Collections.frequency(batches.get(i).inner(), "CheckCash");
      }
      for (int i = 0; i < bots.size(); i++) bots.set(i, stock(bots.get(i), tickets[i], (int) checks[i], txs));
    }
    for (Spec s : specs) {
      if (!s.type().equals("CheckCash")) continue;
      Trader t = trader();
      (s.ok() ? goodChecks : emptyChecks).add(new Owned(t, check(t.wallet, txs, s.ok())));
    }
    run(txs);

    boolean usesNfts = specs.stream().anyMatch(s -> s.type().startsWith("NFTokenC"));
    if (!usesNfts) return;
    List<Trader> collectors = traders.subList(0, Math.min(10, traders.size() / 2));
    for (Trader t : collectors) txs.add(send(t.wallet, base("NFTokenMint", t.wallet.address).put("NFTokenTaxon", 0).put("Flags", 8)));
    run(txs);
    for (Trader t : collectors) {
      JsonNode r = node.call("account_nfts", Node.JSON.createObjectNode().put("account", t.wallet.address).put("ledger_index", "validated"));
      nfts.add(new String[] {t.wallet.address, r.path("account_nfts").path(0).path("NFTokenID").asText()});
    }
    for (Spec s : specs) {
      if (!s.type().equals("NFTokenCancelOffer")) continue;
      Trader t = trader();
      nftOffers.add(new Owned(t, Ids.nftOffer(t.wallet.address, t.wallet.sequence)));
      txs.add(nftOffer(t));
    }
    run(txs);
  }

  /** Gives a bot its tickets and checks: a few it keeps reusing, and the ones its winning batches will use up. */
  private Bot stock(Bot b, long winning, int checks, List<Node.Signed> txs) {
    long count = REUSED_TICKETS + winning;
    if (count > 250) throw new IllegalArgumentException("a bot needs " + count + " tickets, the most is 250: use more --accounts");
    long created = b.wallet.sequence;
    txs.add(send(b.wallet, base("TicketCreate", b.wallet.address).put("TicketCount", count)));
    for (long s = created + 1; s <= created + count; s++) (b.reused.size() < REUSED_TICKETS ? b.reused : b.fresh).add(s);
    b.wallet.sequence += count;
    List<String> made = new ArrayList<>();
    for (int c = 0; c <= checks; c++) made.add(check(b.wallet, txs, true));
    b.checks.addAll(made.subList(1, made.size()));
    return new Bot(b.wallet, b.reused, b.fresh, made.get(0), b.checks);
  }

  private String check(Wallet to, List<Node.Signed> txs, boolean funded) {
    String id = Ids.check(bank.address, bank.sequence);
    ObjectNode t = base("CheckCreate", bank.address).put("Destination", to.address);
    t.set("SendMax", funded ? Node.JSON.getNodeFactory().textNode(xrp(1)) : token("DDD", "1"));
    txs.add(send(bank, t));
    return id;
  }

  private void run(List<Node.Signed> txs) {
    sender.send(txs);
    close();
    txs.clear();
  }

  private void close() {
    node.closeLedger();
  }

  private void load(List<Wallet> wallets) {
    for (Wallet w : wallets) {
      w.sequence = node.call("account_info", Node.JSON.createObjectNode().put("account", w.address)
          .put("ledger_index", "validated")).path("account_data").path("Sequence").asLong();
    }
  }

  // ---- building one transaction from its shape ----

  Node.Signed build(Spec s) {
    return switch (s.type()) {
      case "OfferCreate" -> offerCreate(s);
      case "Payment" -> payment(s);
      case "Batch" -> batch(s);
      case "OfferCancel" -> {
        Trader t = trader();
        yield send(t.wallet, base("OfferCancel", t.wallet.address).put("OfferSequence", oldest(t)));
      }
      case "TrustSet" -> {
        Wallet w = trader().wallet;
        yield send(w, trustSet(w.address));
      }
      case "AccountSet" -> {
        Wallet w = trader().wallet;
        yield send(w, base("AccountSet", w.address));
      }
      case "TicketCreate" -> {
        Wallet w = trader().wallet;
        Node.Signed tx = send(w, base("TicketCreate", w.address).put("TicketCount", 1));
        w.sequence++;
        yield tx;
      }
      case "CheckCreate" -> {
        Wallet w = trader().wallet;
        yield send(w, base("CheckCreate", w.address).put("Destination", trader().wallet.address).put("SendMax", xrp(1)));
      }
      case "CheckCash" -> {
        Owned c = (s.ok() ? goodChecks : emptyChecks).remove();
        ObjectNode t = base("CheckCash", c.trader.wallet.address).put("CheckID", c.id);
        t.set("Amount", s.ok() ? Node.JSON.getNodeFactory().textNode(xrp(1)) : token("DDD", "1"));
        yield send(c.trader.wallet, t);
      }
      case "NFTokenCreateOffer" -> nftOffer(trader());
      case "NFTokenCancelOffer" -> {
        Owned o = nftOffers.remove();
        ObjectNode t = base("NFTokenCancelOffer", o.trader.wallet.address);
        t.putArray("NFTokenOffers").add(o.id);
        yield send(o.trader.wallet, t);
      }
      default -> throw new IllegalArgumentException("cannot build " + s);
    };
  }

  private Node.Signed offerCreate(Spec s) {
    Trader t = trader();
    int flags = (s.has("passive") ? 0x10000 : 0) | (s.has("ioc") ? 0x20000 : 0) | (s.has("fok") ? 0x40000 : 0)
        | (s.has("sell") ? 0x80000 : 0);
    Long replaces = s.has("replace") ? oldest(t) : null;
    if (s.ok() && !s.has("ioc") && !s.has("fok")) return resting(t, flags, replaces);
    ObjectNode o = switch (s.result()) {
      case "tesSUCCESS" -> offer(t.wallet.address, "XRP", 10, "AAA", 9);
      case "tecKILLED" -> offer(t.wallet.address, "XRP", 10, "AAA", 20);
      default -> offer(t.wallet.address, "DDD", 10, "XRP", 10);
    };
    if (replaces != null) o.put("OfferSequence", replaces);
    return send(t.wallet, o.put("Flags", flags));
  }

  /** An offer 10 to 30 percent away from the market, so it waits in the book. */
  private Node.Signed resting(Trader t, int flags, Long replaces) {
    double price = 1.1 + random.nextInt(200) / 1000.0;
    String other = random.nextInt(4) == 0 ? "BBB" : "AAA";
    ObjectNode o = random.nextBoolean() ? offer(t.wallet.address, "XRP", 10, other, 10 * price)
        : offer(t.wallet.address, other, 10, "XRP", 10 * price);
    if (replaces != null) o.put("OfferSequence", replaces);
    if (flags != 0) o.put("Flags", flags);
    t.offers.add(t.wallet.sequence);
    return send(t.wallet, o);
  }

  private long oldest(Trader t) {
    Long s = t.offers.poll();
    return s == null ? 1 : s;
  }

  private Node.Signed payment(Spec s) {
    Wallet from = trader().wallet;
    ObjectNode p = base("Payment", from.address)
        .put("Destination", s.has("self") ? from.address : trader().wallet.address);
    boolean partial = s.has("partial");
    boolean dry = s.result().equals("tecPATH_DRY");
    boolean short_ = s.result().equals("tecPATH_PARTIAL");
    boolean fromXrp = s.has("token") && (s.has("self") || s.has("Paths"));
    int amount = partial || short_ ? 1000 : 1;
    if (s.has("token")) p.set("Amount", token(dry ? "DDD" : "AAA", "" + amount));
    else p.put("Amount", xrp(amount));
    if (s.has("SendMax")) {
      if (fromXrp) p.put("SendMax", xrp(2));
      else p.set("SendMax", token(dry ? "DDD" : "AAA", "2"));
    }
    if (short_ && partial) p.set("DeliverMin", p.get("Amount"));
    if (s.has("Paths")) p.set("Paths", through("BBB"));
    if (partial) p.put("Flags", PARTIAL);
    if (s.has("DestinationTag")) p.put("DestinationTag", random.nextInt(1_000_000));
    if (s.has("Memos")) p.putArray("Memos").addObject().putObject("Memo").put("MemoData", "%064X".formatted(random.nextLong()));
    return send(from, p);
  }

  private Node.Signed nftOffer(Trader t) {
    String[] nft = nfts.get(random.nextInt(nfts.size()));
    if (nft[0].equals(t.wallet.address)) nft = nfts.get((nfts.indexOf(nft) + 1) % nfts.size());
    return send(t.wallet, base("NFTokenCreateOffer", t.wallet.address).put("Owner", nft[0]).put("NFTokenID", nft[1])
        .put("Amount", xrp(1)));
  }

  /**
   * Most mainnet batches are bots chasing the same small price gap: buy, sell back, and undo everything unless it made
   * a profit. The losing ones change nothing, so their tickets stay unused and are sent again, here as on mainnet.
   */
  private Node.Signed batch(Spec s) {
    Bot bot = movesSequence(s) ? oneOff.remove() : bots.get(botTurn++ % bots.size());
    Wallet outer = s.cosigned() ? racers.get(random.nextInt(racers.size())) : bot.wallet;
    List<String> types = s.inner();
    boolean independent = s.parts().get(0).equals("INDEPENDENT");
    int failing = s.applied() || independent ? -1 : Math.max(types.lastIndexOf("Payment"), types.lastIndexOf("OfferCreate"));
    boolean stale = !s.applied() && failing < 0;

    ObjectNode b = base("Batch", outer.address).put("Fee", "300").put("Flags", independent ? 0x80000 : 0x10000);
    int payments = 0;
    for (int k = 0; k < types.size(); k++) {
      ObjectNode t = switch (types.get(k)) {
        case "Payment" -> roundTrip(bot.wallet.address, payments++ % 2 == 0 && types.size() > 1 && k < types.size() - 1, k == failing);
        case "OfferCreate" -> offer(bot.wallet.address, "XRP", 10, "AAA", k == failing ? 20 : 9).put("Flags", 0x40000);
        case "OfferCancel" -> base("OfferCancel", bot.wallet.address).put("OfferSequence", 1);
        case "TrustSet" -> trustSet(bot.wallet.address);
        case "TicketCreate" -> base("TicketCreate", bot.wallet.address).put("TicketCount", 1);
        case "CheckCash" -> base("CheckCash", bot.wallet.address).put("Amount", xrp(1))
            .put("CheckID", s.applied() ? bot.checks.remove() : bot.reusedCheck);
        default -> base("AccountSet", bot.wallet.address);
      };
      long ticket = s.applied() ? bot.fresh.remove() : stale ? 1 + k : bot.reused.get(k);
      t.put("Fee", "0").put("Sequence", 0).put("TicketSequence", ticket).put("SigningPubKey", "")
          .put("Flags", t.path("Flags").asInt() | INNER);
      b.withArray("RawTransactions").addObject().set("RawTransaction", t);
    }
    b.put("Sequence", outer.next()).put("SigningPubKey", outer.publicKey);
    if (s.cosigned()) {
      String signature = bot.wallet.signInner(b);
      b.putArray("BatchSigners").addObject().putObject("BatchSigner").put("Account", bot.wallet.address)
          .put("SigningPubKey", bot.wallet.publicKey).put("TxnSignature", signature);
    }
    return outer.sign(b);
  }

  /** One leg of a round trip: XRP to AAA, or AAA back to XRP. The losing leg asks for more than the market gives. */
  private ObjectNode roundTrip(String account, boolean buy, boolean loses) {
    ObjectNode p = base("Payment", account).put("Destination", account).put("Flags", PARTIAL);
    if (buy) {
      p.set("Amount", token("AAA", "1000000"));
      p.put("SendMax", "330000");
      if (loses) p.set("DeliverMin", token("AAA", "1"));
    } else {
      p.put("Amount", xrp(1_000_000)).put("DeliverMin", loses ? "340000" : "300000");
      p.set("SendMax", token("AAA", "0.33"));
    }
    return p;
  }

  // ---- small pieces ----

  private Trader trader() {
    return traders.get(turn++ % traders.size());
  }

  private Node.Signed send(Wallet w, ObjectNode tx) {
    return w.sign(tx.put("Sequence", w.next()));
  }

  private ObjectNode base(String type, String account) {
    return Node.JSON.createObjectNode().put("TransactionType", type).put("Account", account).put("Fee", "20")
        .put("NetworkID", networkId);
  }

  private ObjectNode trustSet(String account) {
    ObjectNode t = base("TrustSet", account);
    t.set("LimitAmount", token("AAA", "" + (10_000_000_000L + random.nextInt(1_000_000))));
    return t;
  }

  private ObjectNode offer(String account, String gives, double giveAmount, String wants, double wantAmount) {
    ObjectNode o = base("OfferCreate", account);
    o.set("TakerGets", amount(gives, giveAmount));
    o.set("TakerPays", amount(wants, wantAmount));
    return o;
  }

  private JsonNode amount(String currency, double value) {
    return currency.equals("XRP") ? Node.JSON.getNodeFactory().textNode("" + Math.round(value * 1_000_000))
        : token(currency, String.format(Locale.ROOT, "%.6f", value));
  }

  private ObjectNode token(String currency, String value) {
    return Node.JSON.createObjectNode().put("currency", currency).put("issuer", issuer.address).put("value", value);
  }

  private JsonNode through(String currency) {
    var paths = Node.JSON.createArrayNode();
    paths.addArray().addObject().put("currency", currency).put("issuer", issuer.address);
    return paths;
  }

  private static String xrp(long amount) {
    return "" + amount * 1_000_000;
  }
}
