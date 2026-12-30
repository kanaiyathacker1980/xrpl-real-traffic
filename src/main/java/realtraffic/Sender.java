package realtraffic;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Sends transactions from several threads and keeps each account's own transactions in order. */
final class Sender implements AutoCloseable {
  private final Node node;
  private final int threads;
  private final ExecutorService pool;

  Sender(Node node, int threads) {
    this.node = node;
    this.threads = threads;
    this.pool = Executors.newFixedThreadPool(threads);
  }

  void send(List<Node.Signed> txs) {
    List<List<Node.Signed>> lanes = new ArrayList<>();
    for (int i = 0; i < threads; i++) lanes.add(new ArrayList<>());
    for (Node.Signed tx : txs) {
      lanes.get(Math.floorMod(tx.json().path("Account").asText().hashCode(), threads)).add(tx);
    }
    List<Future<?>> running = new ArrayList<>();
    for (List<Node.Signed> lane : lanes) running.add(pool.submit(() -> lane.forEach(node::submit)));
    try {
      for (Future<?> f : running) f.get();
    } catch (ExecutionException e) {
      throw new IllegalStateException(e.getCause().getMessage(), e.getCause());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void close() {
    pool.shutdownNow();
  }
}
