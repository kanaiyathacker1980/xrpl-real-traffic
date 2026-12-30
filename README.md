# xrpl-real-traffic

Sends a private xrpld node the same mix of transactions XRPL mainnet had, and compares it with payments only.

![Real XRPL traffic is harder work than payments: 1.6 times the processor work per transaction and 2.2 times as long to close a ledger, on one private node](results.png)

## Run it
Needs Docker, Java 21, Maven and Python 3.

```sh
python3 -I profile_mainnet.py profile.json   # optional: sample the last 24 hours again
mvn -q package
sh node/start.sh                             # fresh private node, network_id 63001
java -jar target/xrpl-real-traffic.jar --mix real --count 10000 --per-ledger 1000 --accounts 1000 --container xrpl-real-traffic
sh node/start.sh
java -jar target/xrpl-real-traffic.jar --mix payments --count 10000 --per-ledger 1000 --accounts 1000 --container xrpl-real-traffic
```

The tool refuses any node whose network_id is 1024 or lower, or missing. It exits with an error unless every transaction lands with the result it was built to have.

## Mainnet, 2026-12-29T14:20:31Z to 2026-12-30T14:16:40Z
288 ledgers sampled across the day, transactions as submitted (batch contents not counted separately).

| Type | Share |
|---|---|
| OfferCreate | 43.2% |
| Batch | 21.1% |
| Payment | 18.8% |
| OfferCancel | 9.3% |

The mix moves during the day and between samples: an earlier sample the same day had about 30% batches and 16% payments.

## Results
10,000 transactions, 1,000 a ledger, average of five runs each on a GitHub x86 machine (AMD EPYC 9V74), 30 December 2026: [the run](https://github.com/kanaiyathacker1980/xrpl-real-traffic/actions/runs/52790441626).

| Per transaction | Payments only | Real mix | Real / payments |
|---|---|---|---|
| Node CPU | 0.647 ms | 1.031 ms | 1.6 |
| Ledger close | 0.182 ms | 0.405 ms | 2.2 |

All 10,000 ended as planned in every run. In the real mix 1,993 of 2,114 batches succeeded without applying any inner transaction, as most do on mainnet.

## What these numbers are not
- One standalone node: no consensus, no peers, no hubs. It says nothing about network throughput.
- The ledger is tiny (about 1,000 accounts, two tokens), so books, paths and reads are far cheaper than on mainnet.
- The seed changes only the order, so the runs have the same composition.
- 98.9% of the profile is built. The rest (mostly EscrowFinish and some failing results) is listed by each run.
- Failing batches, failing cross-currency payments and order book depth are stand-ins with the same shape and result, not copies of mainnet.

## Tests
`mvn test` for the mix, the network guard, ledger ids and the report. For the batch-creates-a-ticket case, against a running node:

```sh
java -jar target/xrpl-real-traffic.jar --profile test-profiles/batch-creates-ticket.json --count 300 --per-ledger 100 --accounts 60
```
