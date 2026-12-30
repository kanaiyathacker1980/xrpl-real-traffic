package realtraffic;

import java.util.List;

/** Real ledger entries read from mainnet: account, sequence, ledger entry id. */
final class Fixtures {
  /** Transaction 196E1D9CA19E430AFADBD391C70F6E547483EEC660C711F8B37711C4CA881EE6 */
  static List<String> mainnetCheck() {
    return List.of("rCijtXtg83VB3ZduxPjY6thfyKLUrttaq", "106680569", "165CBD866756F9C44C1E3C5D20B64F178A1AC93E2A7D226E08353559C98B4D69");
  }

  /** Transaction 038D25975838755B3DE0B3E8B24C511DAB285FABE88661013E8F1AEA6C02C023 */
  static List<String> mainnetNftOffer() {
    return List.of("rnvvdAaYgTcvwDyakhWcxqCTwNDHQYzcaA", "109029155", "DDEB8CAE46C2454212B5F4745B5E1912EA11EF4B25972F8DB60836459BA7EA6A");
  }
}
