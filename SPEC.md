# XRPL real traffic load tool

**For:** the people testing how fast xrpld can go (XRPLF, Ripple, Xahau, Challenger).

**Problem:** the published 10,000 a second runs send payments. Mainnet does not look like that.

**Done means:** one command sends a private test network the same mix of transactions mainnet had over a chosen day, at a chosen rate, and reports validated transactions a second, ledger times and results by type.

**Steps**
1. Profile mainnet: mix, batch contents, results, ledger sizes (profile_mainnet.py).
2. Build that mix on a local test node: accounts, trust lines, order books, then each transaction type.
3. Check that the mix that lands matches the profile, type by type.
4. Compare payments only against the real mix on the same machine.

**Not included:** changes to xrpld, sending load to any public network (mainnet, testnet or devnet), copying other people's signed transactions.
