package realtraffic;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** One transaction shape from the profile, for example "OfferCreate|tecKILLED|fok". */
record Spec(String type, String result, List<String> parts) {
  private static final Set<String> INNER =
      Set.of("Payment", "OfferCreate", "OfferCancel", "AccountSet", "TrustSet", "CheckCash", "TicketCreate");

  static Spec parse(String line) {
    List<String> p = Arrays.asList(line.split("\\|"));
    return new Spec(p.get(0), p.get(1), p.subList(2, p.size()));
  }

  boolean ok() {
    return result.equals("tesSUCCESS");
  }

  boolean has(String word) {
    return !parts.isEmpty() && Arrays.asList(parts.get(0).split("\\+")).contains(word);
  }

  List<String> inner() {
    return List.of(parts.get(1).split("\\+"));
  }

  boolean applied() {
    return parts.get(2).equals("applied");
  }

  boolean cosigned() {
    return parts.get(3).equals("cosigned");
  }

  /** Whether the tool can build this shape and make it end with this result. */
  boolean supported() {
    return switch (type) {
      case "OfferCreate" -> ok() || result.equals("tecUNFUNDED_OFFER")
          || result.equals("tecKILLED") && (has("fok") || has("ioc"));
      case "Payment" -> ok() || result.equals("tecPATH_DRY") && (has("token") || has("SendMax"))
          || result.equals("tecPATH_PARTIAL") && has("SendMax");
      case "CheckCash" -> ok() || result.equals("tecPATH_PARTIAL");
      case "OfferCancel", "TrustSet", "AccountSet", "TicketCreate", "CheckCreate", "NFTokenCreateOffer",
          "NFTokenCancelOffer" -> ok();
      case "Batch" -> ok() && (parts.get(0).equals("ALLORNOTHING") || parts.get(0).equals("INDEPENDENT"))
          && inner().size() >= 2 && inner().size() <= 8 && INNER.containsAll(inner());
      default -> false;
    };
  }
}
