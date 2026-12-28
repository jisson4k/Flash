# Pons Flash — Live-Verified Addresses (Round 2, 2026-12-28)

Every enabled address below was queried directly against the live RPC or GraphQL endpoint. Unverified or unavailable items remain disabled with the exact reason.

## Pinned Fork Blocks (2026-12-28)

| Chain | RPC URL | Live Block | Pinned Fork Block |
|---|---|---|---|
| Ethereum (1) | `https://ethereum-rpc.publicnode.com` | `26731278` | `26731258` |
| Base (8453) | `https://base-rpc.publicnode.com` | `76501028` | `76501008` |
| Arbitrum (42161) | `https://arbitrum-one-rpc.publicnode.com` | `537545733` | `537545713` |
| Robinhood Chain (4663) | `https://rpc.mainnet.chain.robinhood.com` | `148604295` | `148604275` |

## EVM — Flash Lenders & Routers (Live `eth_getCode` verified 2026-12-28)

| Chain | Contract | Address | Code Size | Status |
|---|---|---|---|---|
| Ethereum (1) | Balancer V2 Vault | `0xBA12222222228d8Ba445958a75a0704d566BF2C8` | 24,512 B | Verified live (0 bps) |
| Ethereum (1) | Morpho Blue | `0xBBBBBbbBBb9cC5e90e3b3Af64bdAF62C37EEFFCb` | 15,623 B | Verified live (0 bps) |
| Ethereum (1) | SparkLend Pool | `0xC13e21B648A5Ee794902342038FF3aDAB66BE987` | 2,400 B | Verified live (0 bps) |
| Ethereum (1) | Aave V3 Pool | `0x87870Bca3F3fD6335C3F4ce8392D69350B4fA4E2` | 2,400 B | Verified live (5 bps) |
| Ethereum (1) | SwapRouter02 | `0x68b3465833fb72A70ecDF485E0e4C7bD8665Fc45` | 24,497 B | Verified live |
| Ethereum (1) | ParaSwap Augustus V6 | `0x6A000F20005980200259B80c5102003040001068` | 24,562 B | Verified live (TX build HTTP 200) |
| Ethereum (1) | Kyber MetaRouter V2 | `0x6131B5fae19EA4f9D964eAc0408E4408b66337b5` | 18,652 B | Verified live |
| Base (8453) | Balancer V2 Vault | `0xBA12222222228d8Ba445958a75a0704d566BF2C8` | 24,512 B | Verified live (0 bps) |
| Base (8453) | Morpho Blue | `0xBBBBBbbBBb9cC5e90e3b3Af64bdAF62C37EEFFCb` | 15,623 B | Verified live (0 bps) |
| Base (8453) | Aave V3 Pool | `0xA238Dd80C259a72e81d7e4664a9801593F98d1c5` | 1,933 B | Verified live (5 bps) |
| Base (8453) | SwapRouter02 | `0x2626664c2603336E57B271c5C0b26F421741e481` | 24,497 B | Verified live |
| Base (8453) | ParaSwap Augustus V6 | `0x6A000F20005980200259B80c5102003040001068` | 24,562 B | Verified live (TX build HTTP 200) |
| Base (8453) | Kyber MetaRouter V2 | `0x6131B5fae19EA4f9D964eAc0408E4408b66337b5` | 18,312 B | Verified live |
| Arbitrum (42161) | Balancer V2 Vault | `0xBA12222222228d8Ba445958a75a0704d566BF2C8` | 24,512 B | Verified live (0 bps) |
| Arbitrum (42161) | Aave V3 Pool | `0x794a61358D6845594F94dc1DB02A252b5b4814aD` | 2,400 B | Verified live (5 bps) |
| Arbitrum (42161) | SwapRouter02 | `0x68b3465833fb72A70ecDF485E0e4C7bD8665Fc45` | 24,497 B | Verified live |
| Arbitrum (42161) | ParaSwap Augustus V6 | `0x6A000F20005980200259B80c5102003040001068` | 24,562 B | Verified live |
| Arbitrum (42161) | Kyber MetaRouter V2 | `0x6131B5fae19EA4f9D964eAc0408E4408b66337b5` | 18,652 B | Verified live |
| Robinhood (4663) | PoolManager | `0x8366a39CC670B4001A1121B8F6A443A643e40951` | 24,009 B | Verified live (`eth_chainId` = 4663) |
| Robinhood (4663) | UniversalRouter | `0x8876789976dEcBfCbBbe364623C63652db8C0904` | 24,546 B | Verified live |
| Robinhood (4663) | Quoter | `0xe202BB8dd524eE9C5E679e5B5809f7A373a982Ef` | 6,159 B | Verified live |
| Robinhood (4663) | StateView | `0xF3334192D15450CdD385c8B70e03f9A6bD9E673b` | 3,531 B | Verified live |
| Robinhood (4663) | Permit2 | `0x000000000022D473030F116dDEE9F6B43aC78BA3` | 9,152 B | Verified live |

## Solana Mainnet (`getAccountInfo` verified)

- Kamino Lending (`KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD`): `executable = true`
- MarginFi v2 (`MFv2hWf31Z9kbCa1snEPYctwafyhdvnV7FZnsebVacA`): `executable = true`
- Save / Solend (`So1endDq2YkqhipRh3WViPa8hdiSpxWy6z3Z6tMCpAo`): `executable = true`
- Jupiter v6 (`JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4`): `executable = true`

## Sui Mainnet (GraphQL `https://graphql.mainnet.sui.io/graphql`)

- DeepBook v3 (`0x2c8d603bc51326b8c13cef9dd07031a408a48dddb541963357661df5d3204809`): verified Move package
- Cetus CLMM (`0x1eabed72c53feb3805120a081dc15963c204dc8d091542592abaf7a35689b2fb`): verified Move package
- Scallop Core (`0xefe8b36d5b2e43728cc323298626b83177803521d195cfb11e15b910e892fddf`): verified Move package

## Not Verified Yet / Disabled and Why

| Item | Reason |
|---|---|
| Euler V2 (Ethereum) | Dynamic per-vault factory; no single canonical pool address verified. |
| Navi Lending (Sui) | Sui GraphQL returned `null` for `0xd899cf7d2b5db716bd2cf55599fb0d5ee38a3061e7b6bb6eebf73fa5bc4c815`. |
| Pons v3 pools (`getLaunchedToken`) on Robinhood Chain | Private repo `jisson4k/PonsLaunchpad` commit `236367d` returned HTTP 404 without GitHub auth, so the Pons Factory address/ABI could not be inspected or verified in this container. Shows `"Trading not supported for this token yet"`. |
| Odos aggregator | Returned HTTP 530 during live endpoint verification; omitted from active calls. |
| KyberSwap rapid polling | Shared cloud IP hit HTTP 429 on back-to-back retry; ParaSwap/Velora is primary with TX build verified HTTP 200. |
| Robinhood Chain `PoolManager` flash loan fork test | `unlockCallback` path is implemented in `FlashExecutor.sol`, but Foundry is unavailable in this container to run a live fork test against `rpc.mainnet.chain.robinhood.com`. Left disabled in the app UI until fork-tested on CI. |
| Liquidation borrower auto-discovery | Requires an external lending indexer API; no mock borrower data is displayed. |
| SPL & Sui direct token transfers / PTB dry-run | Requires verified SPL VersionedTx + ATA creation / Sui BCS PTB assembly; native EVM + ERC-20 send works end-to-end. |
| `FlashExecutor` bytecode inside local container build | `flash_executor.bin` and `flash_executor.sha256` are generated by the `contracts` → `build` jobs in `.github/workflows/ci.yml`. Local builds without Foundry honestly show `"Executor bytecode missing from this build"`. |
