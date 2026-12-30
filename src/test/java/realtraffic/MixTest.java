package realtraffic;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class MixTest {
  static Map<String, Long> profile() {
    Map<String, Long> m = new LinkedHashMap<>();
    m.put("OfferCreate|tesSUCCESS|plain", 600L);
    m.put("Payment|tesSUCCESS|xrp", 300L);
    m.put("Batch|tesSUCCESS|ALLORNOTHING|Payment+Payment|nothing|cosigned", 90L);
    m.put("OracleSet|tesSUCCESS", 10L);
    return m;
  }

  @Test
  void keepsTheSharesExactly() {
    Mix mix = Mix.of(profile(), 990, 1);
    Map<String, Long> got = mix.specs().stream().collect(Collectors.groupingBy(Spec::type, Collectors.counting()));
    assertEquals(Map.of("OfferCreate", 600L, "Payment", 300L, "Batch", 90L), got);
  }

  @Test
  void alwaysReturnsTheNumberAskedFor() {
    for (int n : new int[] {1, 7, 101, 999}) assertEquals(n, Mix.of(profile(), n, 1).specs().size());
  }

  @Test
  void reportsWhatItCannotBuild() {
    Mix mix = Mix.of(profile(), 100, 1);
    assertEquals(Map.of("OracleSet|tesSUCCESS", 10L), mix.unsupported());
    assertEquals(0.99, mix.coverage(), 1e-9);
  }

  @Test
  void sameSeedGivesTheSameOrder() {
    assertEquals(Mix.of(profile(), 200, 5).specs(), Mix.of(profile(), 200, 5).specs());
    assertNotEquals(Mix.of(profile(), 200, 5).specs(), Mix.of(profile(), 200, 6).specs());
  }

  @Test
  void aProfileWithNothingBuildableIsAnError() {
    assertThrows(IllegalArgumentException.class, () -> Mix.of(Map.of("OracleSet|tesSUCCESS", 1L), 10, 1));
  }

  @Test
  void onlyPrivateNetworksAreAccepted() {
    for (Integer id : new Integer[] {null, 0, 1, 2, 1024}) {
      assertThrows(IllegalStateException.class, () -> Node.requirePrivate(id), "network_id " + id);
    }
    assertEquals(63001, Node.requirePrivate(63001));
  }

  @Test
  void ledgerObjectIdsMatchMainnet() {
    // A real check: created and cashed on mainnet, id taken from the ledger.
    List<String> real = Fixtures.mainnetCheck();
    assertEquals(real.get(2), Ids.check(real.get(0), Long.parseLong(real.get(1))));
    List<String> offer = Fixtures.mainnetNftOffer();
    assertEquals(offer.get(2), Ids.nftOffer(offer.get(0), Long.parseLong(offer.get(1))));
  }
}
