package realtraffic;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import org.xrpl.xrpl4j.codec.addresses.AddressCodec;
import org.xrpl.xrpl4j.model.transactions.Address;

/** Ledger entry ids: the first half of SHA-512 over a type code, the account and the sequence. */
final class Ids {
  static String check(String account, long sequence) {
    return id('C', account, sequence);
  }

  static String nftOffer(String account, long sequence) {
    return id('q', account, sequence);
  }

  private static String id(char space, String account, long sequence) {
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      out.writeShort(space);
      out.write(AddressCodec.getInstance().decodeAccountId(Address.of(account)).toByteArray());
      out.writeInt((int) sequence);
      byte[] hash = MessageDigest.getInstance("SHA-512").digest(bytes.toByteArray());
      return HexFormat.of().withUpperCase().formatHex(Arrays.copyOf(hash, 32));
    } catch (IOException | GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
