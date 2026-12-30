package realtraffic;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;
import org.xrpl.xrpl4j.codec.binary.XrplBinaryCodec;
import org.xrpl.xrpl4j.crypto.keys.PublicKey;
import org.xrpl.xrpl4j.model.jackson.ObjectMapperFactory;
import org.xrpl.xrpl4j.model.transactions.Address;
import org.xrpl.xrpl4j.model.transactions.Batch;

/** A throwaway account with its key and next sequence number. */
final class Wallet {
  private static final HexFormat HEX = HexFormat.of().withUpperCase();
  private static final XrplBinaryCodec CODEC = XrplBinaryCodec.getInstance();
  private static final ObjectMapper MODEL = ObjectMapperFactory.create();
  private final Ed25519PrivateKeyParameters key = new Ed25519PrivateKeyParameters(new SecureRandom());
  final String publicKey = "ED" + HEX.formatHex(key.generatePublicKey().getEncoded());
  final String address = PublicKey.fromBase16EncodedPublicKey(publicKey).deriveAddress().value();
  long sequence;

  long next() {
    return sequence++;
  }

  Node.Signed sign(ObjectNode tx) {
    try {
      tx.put("SigningPubKey", publicKey);
      tx.put("TxnSignature", signature(HEX.parseHex(CODEC.encodeForSigning(tx.toString()))));
      return new Node.Signed(CODEC.encode(tx.toString()), tx);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("cannot sign " + tx, e);
    }
  }

  /** The signature an account other than the sender adds to a batch that contains its transactions. */
  String signInner(ObjectNode batch) {
    try {
      Batch model = MODEL.treeToValue(batch, Batch.class);
      return signature(CODEC.encodeForBatchInnerSigning(model, Address.of(address)).toByteArray());
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("cannot sign inside " + batch, e);
    }
  }

  private String signature(byte[] message) {
    Ed25519Signer signer = new Ed25519Signer();
    signer.init(true, key);
    signer.update(message, 0, message.length);
    return HEX.formatHex(signer.generateSignature());
  }
}
