package realtraffic;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReportTest {
  private static final Mix MIX = new Mix(List.of(), Map.of(), 1);

  private static boolean check(String spec, String ledger) throws Exception {
    Report r = new Report(Map.of("AA", Spec.parse(spec)));
    r.add(Node.JSON.readTree(ledger));
    return r.print(MIX);
  }

  @Test
  void passesWhenTheResultIsThePlannedOne() throws Exception {
    assertTrue(check("OfferCreate|tecKILLED|fok", "[{'hash':'AA','metaData':{'TransactionResult':'tecKILLED'}}]".replace('\'', '"')));
  }

  @Test
  void failsOnAnotherResult() throws Exception {
    assertFalse(check("OfferCreate|tecKILLED|fok", "[{'hash':'AA','metaData':{'TransactionResult':'tesSUCCESS'}}]".replace('\'', '"')));
  }

  @Test
  void failsWhenATransactionIsMissing() throws Exception {
    assertFalse(check("OfferCreate|tecKILLED|fok", "[]"));
  }

  @Test
  void failsWhenABatchThatShouldLoseAppliesItsInnerTransactions() throws Exception {
    String batch = "Batch|tesSUCCESS|ALLORNOTHING|Payment+Payment|nothing|own";
    String outer = "{'hash':'AA','metaData':{'TransactionResult':'tesSUCCESS'}}";
    String inner = ",{'hash':'BB','metaData':{'TransactionResult':'tesSUCCESS','ParentBatchID':'AA'}}";
    assertTrue(check(batch, ("[" + outer + "]").replace('\'', '"')));
    assertFalse(check(batch, ("[" + outer + inner + "]").replace('\'', '"')));
  }
}
