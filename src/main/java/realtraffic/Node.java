package realtraffic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** The few JSON-RPC calls the tool needs. */
final class Node {
  static final ObjectMapper JSON = new ObjectMapper();
  private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private final URI url;

  Node(String url) {
    this.url = URI.create(url);
  }

  /** Ids up to 1024 are public or historic networks, and their transactions carry no network id. */
  static int requirePrivate(Integer networkId) {
    if (networkId == null || networkId <= 1024) {
      throw new IllegalStateException("refusing to send load: network_id is " + networkId
          + ", and this tool only runs against private networks with an id above 1024");
    }
    return networkId;
  }

  int privateNetworkId() {
    JsonNode id = call("server_info", JSON.createObjectNode()).path("info").path("network_id");
    return requirePrivate(id.isInt() ? id.asInt() : null);
  }

  JsonNode call(String method, ObjectNode params) {
    ObjectNode body = JSON.createObjectNode().put("method", method);
    body.putArray("params").add(params);
    try {
      HttpResponse<String> r = http.send(HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(120))
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
      if (r.statusCode() != 200) throw new IllegalStateException(method + ": HTTP " + r.statusCode() + " " + r.body());
      JsonNode result = JSON.readTree(r.body()).path("result");
      if (!result.path("status").asText().equals("success")) throw new IllegalStateException(method + ": " + result);
      return result;
    } catch (IOException e) {
      throw new IllegalStateException(method + " failed against " + url, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /** Sends one signed transaction. Anything the open ledger did not take is an error. */
  void submit(Signed tx) {
    JsonNode r = call("submit", JSON.createObjectNode().put("tx_blob", tx.blob()));
    String code = r.path("engine_result").asText();
    if (!code.startsWith("tes") && !code.startsWith("tec")) {
      throw new IllegalStateException("not applied: " + code + " (" + r.path("engine_result_message").asText()
          + ") for " + tx.json());
    }
  }

  long closeLedger() {
    call("ledger_accept", JSON.createObjectNode());
    return call("ledger", JSON.createObjectNode().put("ledger_index", "validated")).path("ledger_index").asLong();
  }

  JsonNode transactions(long ledger) {
    return call("ledger", JSON.createObjectNode().put("ledger_index", ledger).put("transactions", true)
        .put("expand", true)).path("ledger").path("transactions");
  }

  record Signed(String blob, ObjectNode json) {}
}
