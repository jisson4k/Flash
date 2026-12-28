# Pons Flash — Handoff (Round 2, v2.0.0 / versionCode 5)

## How to Push to `pons-flash` and Trigger GitHub Actions CI

Because this cloud container has no `.git` repository, remote, or GitHub token, export/download the project ZIP and push it into a local clone of `jisson4k/PonsLaunchpad` on branch **`pons-flash`** (never push directly to `main`):

```bash
git checkout -B pons-flash origin/main
# Replace files with the exported Pons Flash workspace
git add .
git commit -m "Pons Flash v2.0.0 Round 2"
git push -u origin pons-flash
```

Every push to `pons-flash` triggers `.github/workflows/ci.yml`:
1. **`contracts`**: Runs `forge build` and `forge test -vvv` (pinned forks on Eth `26731258`, Base `76501008`, Arb `537545713`), uploading `flash-executor`.
2. **`build`**: Embeds `flash_executor.bin` + `flash_executor.sha256` into `app/src/main/assets/`, runs `testDebugUnitTest`, builds `PonsFlash-v2.0.0-debug.apk` and signed `PonsFlash-v2.0.0.apk`, verifies with `apksigner`.
3. **`emulator`**: Runs `connectedDebugAndroidTest` (`PonsFlashUiTest`) and `ci/emulator_check.sh`, uploading screenshots, UI dumps, and logcat in `emulator-out`.
4. **`release`**: Skipped on `pons-flash` — only runs on manual `workflow_dispatch` on `main`.

## Bringing Back Pons v3 Buy/Sell (Optional Follow-Up)

Once in the repo where commit `236367d` is accessible, inspect `crypto/PonsContractsConfig.kt` and `crypto/TradeEngine.kt` on `main` and port `getLaunchedToken(token)` / Pons hook pricing into `SwapEngine.kt` and `WalletScreen.kt`. Until then, Pons v3 pool trading stays honestly unimplemented.

## Architecture Notes

- **Identity**: `applicationId = "com.nabil.ponsflash"`, `versionName = "2.0.0"`, `versionCode = 5`, `signingConfigs` untouched.
- **UI**: 100% MIUIX `0.9.5-rc06` (`minSdk = 24`), zero Material 3.
- **Single-Owner Tabs**: Swap/Send/Deploy live only in Wallet; Flash simulation & execution live only in Flash; Discover is read-only; Positions is owner positions + plain lending; Activity is read-only history & receipt polling.
