package com.nabil.ponslauncher.ui.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nabil.ponslauncher.crypto.ChainRegistry
import com.nabil.ponslauncher.crypto.DexAggregatorClient
import com.nabil.ponslauncher.crypto.EvmCrypto
import com.nabil.ponslauncher.crypto.EvmRpcClient
import com.nabil.ponslauncher.crypto.EvmTxResult
import com.nabil.ponslauncher.crypto.FlashAbi
import com.nabil.ponslauncher.crypto.KeyVault
import com.nabil.ponslauncher.crypto.MultiChainKeys
import com.nabil.ponslauncher.crypto.SolanaRpcClient
import com.nabil.ponslauncher.crypto.SuiGraphQlClient
import com.nabil.ponslauncher.crypto.SwapEngine
import com.nabil.ponslauncher.crypto.TradeAbi
import com.nabil.ponslauncher.data.ActivityRecord
import com.nabil.ponslauncher.data.AppTab
import com.nabil.ponslauncher.data.AppThemeMode
import com.nabil.ponslauncher.data.ArbitrageOpportunity
import com.nabil.ponslauncher.data.ChainFamily
import com.nabil.ponslauncher.data.ChainSpec
import com.nabil.ponslauncher.data.FlashPrefill
import com.nabil.ponslauncher.data.FlashSettings
import com.nabil.ponslauncher.data.FlashSimulationResult
import com.nabil.ponslauncher.data.FlashStrategy
import com.nabil.ponslauncher.data.LendingPosition
import com.nabil.ponslauncher.data.LiquidationOpportunity
import com.nabil.ponslauncher.data.LocalPrefsStore
import com.nabil.ponslauncher.data.MultiChainWallet
import com.nabil.ponslauncher.data.PriceService
import com.nabil.ponslauncher.data.RpcTestStatus
import com.nabil.ponslauncher.data.SwapQuoteResult
import com.nabil.ponslauncher.data.TokenHolding
import com.nabil.ponslauncher.data.TokenSpec
import com.nabil.ponslauncher.data.TxStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

data class FlashUiState(
    val selectedTab: AppTab = AppTab.DISCOVER,
    val settingsOpen: Boolean = false,
    val settings: FlashSettings = FlashSettings(),
    val wallets: List<MultiChainWallet> = emptyList(),
    val activeWalletId: String? = null,
    val nativePricesUsd: Map<String, Double> = emptyMap(),
    val balances: List<TokenHolding> = emptyList(),
    val customTokens: List<TokenSpec> = emptyList(),
    val balancesLoading: Boolean = false,
    val arbitrageOpps: List<ArbitrageOpportunity> = emptyList(),
    val liquidationOpps: List<LiquidationOpportunity> = emptyList(),
    val discoverScanning: Boolean = false,
    val discoverError: String? = null,
    val flashPrefill: FlashPrefill? = null,
    val flashSimulation: FlashSimulationResult? = null,
    val flashSimulating: Boolean = false,
    val flashExecuting: Boolean = false,
    val positions: List<LendingPosition> = emptyList(),
    val positionsLoading: Boolean = false,
    val positionsStatus: String? = null,
    val walletSwapQuote: SwapQuoteResult? = null,
    val walletActionMessage: String? = null,
    val walletBusy: Boolean = false,
    val executorsByChain: Map<String, String> = emptyMap(),
    val hasExecutorBytecode: Boolean = false,
    val executorBytecodeHashOk: Boolean = false,
    val deployGasEstimateEth: String? = null,
    val activity: List<ActivityRecord> = emptyList(),
    val rpcTestResults: Map<String, RpcTestStatus> = emptyMap(),
    val rpcTestingChainId: String? = null,
    val addressesMarkdown: String = "",
    val revealedSeedWords: String? = null
) {
    val activeWallet: MultiChainWallet?
        get() = wallets.firstOrNull { it.id == activeWalletId } ?: wallets.firstOrNull()

    fun executorFor(chainId: String): String? {
        val wid = activeWallet?.id ?: return null
        return executorsByChain["${wid}_$chainId"] ?: executorsByChain[chainId]
    }
}

class FlashViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application
    private val prefs = LocalPrefsStore(application)
    private val vault = KeyVault(application)
    private val evmRpc = EvmRpcClient()
    private val swapEngine = SwapEngine(evmRpc)
    private val solRpc = SolanaRpcClient()
    private val suiGql = SuiGraphQlClient()
    private val aggregators = DexAggregatorClient()
    private val prices = PriceService()

    private val _uiState = MutableStateFlow(FlashUiState())
    val uiState: StateFlow<FlashUiState> = _uiState.asStateFlow()

    init {
        val loadedSettings = prefs.loadSettings()
        val (loadedWallets, activeId) = prefs.loadWallets()
        val executors = prefs.loadExecutors()
        val history = prefs.loadActivity()
        val customTokens = prefs.loadCustomTokens()
        val addressesDoc = runCatching {
            application.assets.open("ADDRESSES.md").bufferedReader().use { it.readText() }
        }.getOrDefault("ADDRESSES.md asset missing.")
        val (hasBin, hashOk) = checkExecutorAssets()
        _uiState.value = FlashUiState(
            settings = loadedSettings,
            wallets = loadedWallets,
            activeWalletId = activeId,
            executorsByChain = executors,
            hasExecutorBytecode = hasBin,
            executorBytecodeHashOk = hashOk,
            customTokens = customTokens,
            activity = history,
            addressesMarkdown = addressesDoc
        )
        if (loadedWallets.isNotEmpty()) {
            refreshBalances()
            refreshPositions()
        }
        viewModelScope.launch {
            val p = prices.fetchNativePricesUsd()
            _uiState.update { it.copy(nativePricesUsd = p) }
        }
    }

    private fun checkExecutorAssets(): Pair<Boolean, Boolean> {
        return runCatching {
            val bin = appContext.assets.open("flash_executor.bin").bufferedReader().use { it.readText() }.trim()
            val expectedHash = appContext.assets.open("flash_executor.sha256").bufferedReader().use { it.readText() }.trim().lowercase(Locale.US)
            val clean = bin.removePrefix("0x").removePrefix("0X")
            if (clean.isEmpty()) return@runCatching false to false
            val bytes = EvmCrypto.hexToBytes(clean)
            val actualHash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            true to (expectedHash.isNotEmpty() && actualHash == expectedHash)
        }.getOrDefault(false to false)
    }

    private fun loadVerifiedExecutorBytecodeHex(): String? {
        val (has, ok) = checkExecutorAssets()
        if (!has || !ok) return null
        return runCatching {
            appContext.assets.open("flash_executor.bin").bufferedReader().use { it.readText() }.trim()
        }.getOrNull()
    }

    fun selectTab(tab: AppTab) = _uiState.update { it.copy(selectedTab = tab, settingsOpen = false) }
    fun setSettingsOpen(open: Boolean) = _uiState.update { it.copy(settingsOpen = open) }

    fun openFlashWithPrefill(prefill: FlashPrefill) {
        _uiState.update {
            it.copy(
                selectedTab = AppTab.FLASH,
                settingsOpen = false,
                flashPrefill = prefill,
                flashSimulation = null
            )
        }
    }

    // ---------- Settings ----------
    fun setThemeMode(mode: AppThemeMode) {
        val updated = _uiState.value.settings.copy(themeMode = mode)
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun updateDefaults(slippagePct: Double, minProfitUsd: Double) {
        val updated = _uiState.value.settings.copy(
            defaultSlippagePct = slippagePct.coerceIn(0.05, 25.0),
            minProfitUsd = minProfitUsd.coerceAtLeast(0.0)
        )
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun toggleChainEnabled(chainId: String, enabled: Boolean) {
        val current = _uiState.value.settings.enabledChainIds.toMutableSet()
        if (enabled) current.add(chainId) else if (current.size > 1) current.remove(chainId)
        val updated = _uiState.value.settings.copy(enabledChainIds = current)
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun setCustomRpc(chainId: String, rpcUrl: String) {
        val map = _uiState.value.settings.customRpcByChain.toMutableMap()
        val trimmed = rpcUrl.trim()
        if (trimmed.isEmpty()) map.remove(chainId) else map[chainId] = trimmed
        val updated = _uiState.value.settings.copy(customRpcByChain = map)
        prefs.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
    }

    fun testChainRpc(chain: ChainSpec) {
        val url = _uiState.value.settings.rpcUrlFor(chain)
        _uiState.update { it.copy(rpcTestingChainId = chain.id) }
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            val status = when (chain.family) {
                ChainFamily.EVM -> evmRpc.getBlockNumber(url).fold(
                    onSuccess = { RpcTestStatus(true, (System.currentTimeMillis() - start).toInt(), "Block #$it") },
                    onFailure = { RpcTestStatus(false, error = it.message ?: "Failed") }
                )
                ChainFamily.SOLANA -> solRpc.getSlot(url).fold(
                    onSuccess = { RpcTestStatus(true, (System.currentTimeMillis() - start).toInt(), "Slot $it") },
                    onFailure = { RpcTestStatus(false, error = it.message ?: "Failed") }
                )
                ChainFamily.SUI -> suiGql.getLatestCheckpoint(url).fold(
                    onSuccess = { RpcTestStatus(true, (System.currentTimeMillis() - start).toInt(), "Checkpoint $it") },
                    onFailure = { RpcTestStatus(false, error = it.message ?: "Failed") }
                )
            }
            _uiState.update {
                it.copy(
                    rpcTestingChainId = null,
                    rpcTestResults = it.rpcTestResults + (chain.id to status)
                )
            }
        }
    }

    // ---------- Wallets ----------
    fun createNewWallet(nickname: String) {
        runCatching {
            val words = MultiChainKeys.generateMnemonic12()
            val (wallet, evmPk, phrase) = MultiChainKeys.deriveWalletFromMnemonic(words, nickname)
            vault.storePrivateKey(wallet.id, evmPk)
            vault.storeSeedPhrase(wallet.id, phrase)
            val next = _uiState.value.wallets + wallet
            prefs.saveWallets(next, wallet.id)
            _uiState.update {
                it.copy(
                    wallets = next,
                    activeWalletId = wallet.id,
                    revealedSeedWords = phrase,
                    walletActionMessage = "Created ${wallet.nickname} (EVM, Solana, Sui)"
                )
            }
            refreshBalances()
            refreshPositions()
        }.onFailure { err ->
            _uiState.update { it.copy(walletActionMessage = err.message ?: "Wallet creation failed") }
        }
    }

    fun importSeedWallet(seedInput: String, nickname: String) {
        runCatching {
            val words = seedInput.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val (wallet, evmPk, phrase) = MultiChainKeys.deriveWalletFromMnemonic(words, nickname)
            vault.storePrivateKey(wallet.id, evmPk)
            vault.storeSeedPhrase(wallet.id, phrase)
            val next = _uiState.value.wallets + wallet
            prefs.saveWallets(next, wallet.id)
            _uiState.update {
                it.copy(
                    wallets = next,
                    activeWalletId = wallet.id,
                    walletActionMessage = "Imported ${wallet.nickname} (EVM, Solana, Sui)"
                )
            }
            refreshBalances()
            refreshPositions()
        }.onFailure { err ->
            _uiState.update { it.copy(walletActionMessage = err.message ?: "Invalid seed phrase") }
        }
    }

    fun importPrivateKeyWallet(pkHex: String, nickname: String) {
        runCatching {
            val (wallet, cleanPk) = MultiChainKeys.deriveWalletFromEvmPrivateKey(pkHex, nickname)
            vault.storePrivateKey(wallet.id, cleanPk)
            val next = _uiState.value.wallets + wallet
            prefs.saveWallets(next, wallet.id)
            _uiState.update {
                it.copy(
                    wallets = next,
                    activeWalletId = wallet.id,
                    walletActionMessage = "Imported ${wallet.nickname} (EVM only — Solana/Sui require a seed phrase)"
                )
            }
            refreshBalances()
            refreshPositions()
        }.onFailure { err ->
            _uiState.update { it.copy(walletActionMessage = err.message ?: "Invalid private key") }
        }
    }

    fun switchWallet(walletId: String) {
        prefs.saveWallets(_uiState.value.wallets, walletId)
        _uiState.update { it.copy(activeWalletId = walletId, revealedSeedWords = null) }
        refreshBalances()
        refreshPositions()
    }

    fun clearRevealedSeed() = _uiState.update { it.copy(revealedSeedWords = null) }
    fun clearWalletMessage() = _uiState.update { it.copy(walletActionMessage = null) }

    fun addCustomToken(chainId: String, tokenAddress: String) {
        val clean = tokenAddress.trim()
        if (!EvmCrypto.isValidAddress(clean)) {
            _uiState.update { it.copy(walletActionMessage = "Invalid ERC-20 contract address.") }
            return
        }
        val ch = ChainRegistry.chainById(chainId)
        if (ch.family != ChainFamily.EVM) {
            _uiState.update { it.copy(walletActionMessage = "Custom token lookup currently supports EVM chains.") }
            return
        }
        val url = _uiState.value.settings.rpcUrlFor(ch)
        _uiState.update { it.copy(walletBusy = true) }
        viewModelScope.launch {
            val res = evmRpc.ethCallBatch(
                url,
                listOf(
                    clean to TradeAbi.erc20Symbol(),
                    clean to TradeAbi.erc20Name(),
                    clean to TradeAbi.erc20Decimals()
                )
            ).getOrNull()
            val symbol = TradeAbi.decodeString(res?.getOrNull(0)) ?: clean.take(6)
            val name = TradeAbi.decodeString(res?.getOrNull(1)) ?: symbol
            val decimals = TradeAbi.words(res?.getOrNull(2)).firstOrNull()?.toInt()?.coerceIn(0, 36) ?: 18
            val spec = TokenSpec(chainId, symbol, name, EvmCrypto.toChecksumAddress(clean), decimals)
            val updated = (_uiState.value.customTokens.filterNot {
                it.chainId == chainId && it.address.equals(spec.address, ignoreCase = true)
            }) + spec
            prefs.saveCustomTokens(updated)
            _uiState.update { it.copy(walletBusy = false, customTokens = updated, walletActionMessage = "Added $symbol on ${ch.name}") }
            refreshBalances()
        }
    }

    fun refreshBalances() {
        val wallet = _uiState.value.activeWallet ?: return
        val enabledIds = _uiState.value.settings.enabledChainIds
        val settings = _uiState.value.settings
        val customs = _uiState.value.customTokens
        _uiState.update { it.copy(balancesLoading = true) }
        viewModelScope.launch {
            val spot = prices.fetchNativePricesUsd()
            val results = ChainRegistry.CHAINS.filter { it.id in enabledIds }.map { ch ->
                async {
                    val url = settings.rpcUrlFor(ch)
                    val out = mutableListOf<TokenHolding>()
                    when (ch.family) {
                        ChainFamily.EVM -> {
                            evmRpc.getBalance(url, wallet.evmAddress).getOrNull()?.let { wei ->
                                val bal = wei.toBigDecimal().divide(BigDecimal.TEN.pow(ch.nativeDecimals), MathContext.DECIMAL64).toDouble()
                                out += TokenHolding(ch.id, ch.nativeSymbol, ch.name, TradeAbi.ZERO, ch.nativeDecimals, wei.toString(), bal, spot[ch.id], true)
                            }
                            val tokens = (ChainRegistry.tokensForChain(ch.id) + customs.filter { it.chainId == ch.id })
                                .distinctBy { it.address.lowercase(Locale.US) }
                            if (tokens.isNotEmpty()) {
                                val calls = tokens.map { it.address to TradeAbi.erc20BalanceOf(wallet.evmAddress) }
                                val res = evmRpc.ethCallBatch(url, calls).getOrNull().orEmpty()
                                tokens.forEachIndexed { idx, tk ->
                                    val raw = TradeAbi.words(res.getOrNull(idx)).firstOrNull() ?: BigInteger.ZERO
                                    if (raw.signum() > 0 || customs.any { it.address.equals(tk.address, true) && it.chainId == ch.id }) {
                                        val bal = raw.toBigDecimal().divide(BigDecimal.TEN.pow(tk.decimals), MathContext.DECIMAL64).toDouble()
                                        out += TokenHolding(ch.id, tk.symbol, tk.name, tk.address, tk.decimals, raw.toString(), bal, prices.priceForSymbol(ch.id, tk.symbol, spot), false)
                                    }
                                }
                            }
                        }
                        ChainFamily.SOLANA -> if (wallet.solanaAddress.isNotBlank()) {
                            solRpc.getBalanceLamports(url, wallet.solanaAddress).getOrNull()?.let { lam ->
                                val bal = lam.toDouble() / 1e9
                                out += TokenHolding(ch.id, "SOL", "Solana", ch.wrappedNative, 9, lam.toString(), bal, spot["sol"], true)
                            }
                        }
                        ChainFamily.SUI -> if (wallet.suiAddress.isNotBlank()) {
                            suiGql.getSuiBalanceMist(url, wallet.suiAddress).getOrNull()?.let { mist ->
                                val bal = mist.toBigDecimal().divide(BigDecimal.TEN.pow(9), MathContext.DECIMAL64).toDouble()
                                out += TokenHolding(ch.id, "SUI", "Sui", ch.wrappedNative, 9, mist.toString(), bal, spot["sui"], true)
                            }
                        }
                    }
                    out
                }
            }.awaitAll().flatten()
            _uiState.update { it.copy(nativePricesUsd = spot, balances = results, balancesLoading = false) }
        }
    }

    // ---------- FlashExecutor Deploy ----------
    fun estimateExecutorDeployGas(chainId: String) {
        val wallet = _uiState.value.activeWallet ?: return
        val bytecode = loadVerifiedExecutorBytecodeHex() ?: return
        val ch = ChainRegistry.chainById(chainId)
        val url = _uiState.value.settings.rpcUrlFor(ch)
        val initCode = FlashAbi.executorConstructorCalldata(bytecode, emptyList())
        viewModelScope.launch {
            val gas = evmRpc.estimateGas(url, wallet.evmAddress, "", initCode).getOrNull() ?: return@launch
            val price = evmRpc.getGasPrice(url).getOrNull() ?: return@launch
            val costEth = gas.multiply(price).toBigDecimal().divide(BigDecimal.TEN.pow(18), MathContext.DECIMAL64).toDouble()
            _uiState.update { it.copy(deployGasEstimateEth = String.format(Locale.US, "%.6f %s", costEth, ch.nativeSymbol)) }
        }
    }

    fun deployFlashExecutor(chainId: String) {
        val wallet = _uiState.value.activeWallet ?: return
        val pk = vault.getPrivateKey(wallet.id) ?: return
        val bytecode = loadVerifiedExecutorBytecodeHex()
        if (bytecode == null) {
            _uiState.update { it.copy(walletActionMessage = "Executor bytecode missing from this build") }
            return
        }
        val chain = ChainRegistry.chainById(chainId)
        val url = _uiState.value.settings.rpcUrlFor(chain)
        val targets = ChainRegistry.allowlistedTargetsForChain(chainId)
        val initCode = FlashAbi.executorConstructorCalldata(bytecode, targets)
        _uiState.update { it.copy(walletBusy = true, walletActionMessage = "Deploying FlashExecutor on ${chain.name}…") }
        viewModelScope.launch {
            when (val res = evmRpc.sendSignedDeployment(chain, url, pk, wallet.evmAddress, initCode)) {
                is EvmTxResult.Sent -> {
                    appendActivity(wallet.id, chainId, "Deploy FlashExecutor", "Deploy + allowlist ${targets.size} targets", TxStatus.PENDING, res.txHash, "${chain.explorerBaseUrl}/tx/${res.txHash}")
                    val receipt = evmRpc.getTransactionReceipt(url, res.txHash).getOrNull()
                    val deployed = receipt?.contractAddress
                    if (deployed != null) {
                        val updated = _uiState.value.executorsByChain + ("${wallet.id}_$chainId" to deployed)
                        prefs.saveExecutors(updated)
                        _uiState.update { it.copy(walletBusy = false, executorsByChain = updated, walletActionMessage = "Deployed FlashExecutor: ${deployed.take(12)}…") }
                    } else {
                        _uiState.update { it.copy(walletBusy = false, walletActionMessage = "Deploy sent (${res.txHash.take(12)}…). Poll Activity once mined.") }
                    }
                }
                is EvmTxResult.Error -> _uiState.update { it.copy(walletBusy = false, walletActionMessage = "Deploy failed: ${res.message}") }
            }
        }
    }

    // ---------- Discover (read-only) ----------
    fun scanArbitrageOpportunities() {
        val enabledIds = _uiState.value.settings.enabledChainIds
        val settings = _uiState.value.settings
        _uiState.update { it.copy(discoverScanning = true, discoverError = null) }
        viewModelScope.launch {
            val spot = prices.fetchNativePricesUsd()
            val opps = mutableListOf<ArbitrageOpportunity>()
            val errs = mutableListOf<String>()
            ChainRegistry.CHAINS.filter { it.id in enabledIds && (it.family == ChainFamily.EVM || it.family == ChainFamily.SOLANA) }.forEach { ch ->
                if (ch.family == ChainFamily.EVM && ch.kyberChainSlug.isNotBlank()) {
                    val tokens = ChainRegistry.tokensForChain(ch.id)
                    val wrapped = tokens.firstOrNull { !it.isStable } ?: return@forEach
                    val stable = tokens.firstOrNull { it.isStable } ?: return@forEach
                    val amountIn = BigInteger.TEN.pow(wrapped.decimals)
                    val legA = aggregators.fetchParaSwapQuote(ch, wrapped.address, wrapped.decimals, stable.address, stable.decimals, amountIn)
                    val mid = legA.getOrNull()
                    if (mid != null) {
                        val legB = aggregators.fetchParaSwapQuote(ch, stable.address, stable.decimals, wrapped.address, wrapped.decimals, mid.amountOutRaw)
                        val back = legB.getOrNull()
                        if (back != null) {
                            val tokenPrice = prices.priceForSymbol(ch.id, wrapped.symbol, spot) ?: 0.0
                            val grossDiffUsd = (back.amountOutHuman - 1.0) * tokenPrice
                            val loanFeeBps = ChainRegistry.lendersForChain(ch.id).firstOrNull { it.verified }?.feeBps ?: 5
                            val estLoanFeeUsd = tokenPrice * (loanFeeBps / 10_000.0)
                            val gasPrice = evmRpc.getGasPrice(settings.rpcUrlFor(ch)).getOrNull() ?: BigInteger.ZERO
                            val estGasEth = gasPrice.toBigDecimal().multiply(BigDecimal.valueOf(350_000L))
                                .divide(BigDecimal.TEN.pow(18), MathContext.DECIMAL64).toDouble()
                            val estGasUsd = estGasEth * (spot[ch.id] ?: 0.0)
                            opps += ArbitrageOpportunity(
                                id = "${ch.id}_${wrapped.symbol}_${stable.symbol}",
                                chainId = ch.id,
                                pairLabel = "${wrapped.symbol}/${stable.symbol}",
                                tokenInAddress = wrapped.address,
                                tokenInSymbol = wrapped.symbol,
                                tokenInDecimals = wrapped.decimals,
                                tokenOutAddress = stable.address,
                                tokenOutSymbol = stable.symbol,
                                tokenOutDecimals = stable.decimals,
                                amountInHuman = "1.0",
                                routeABuy = "ParaSwap",
                                routeBSell = "ParaSwap",
                                routeAOutHuman = mid.amountOutHuman,
                                routeBOutHuman = back.amountOutHuman,
                                grossDiffUsd = grossDiffUsd,
                                estLoanFeeUsd = estLoanFeeUsd,
                                estGasUsd = estGasUsd,
                                netProfitUsd = grossDiffUsd - estLoanFeeUsd - estGasUsd
                            )
                        } else {
                            errs += "${ch.name}: ${legB.exceptionOrNull()?.message}"
                        }
                    } else {
                        errs += "${ch.name}: ${legA.exceptionOrNull()?.message}"
                    }
                } else if (ch.family == ChainFamily.SOLANA) {
                    val solMint = "So11111111111111111111111111111111111111112"
                    val usdcMint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
                    val legA = aggregators.fetchJupiterQuote(solMint, usdcMint, BigInteger.TEN.pow(9), 6).getOrNull()
                    if (legA != null) {
                        val legB = aggregators.fetchJupiterQuote(usdcMint, solMint, legA.amountOutRaw, 9).getOrNull()
                        if (legB != null) {
                            val solPrice = spot["sol"] ?: 0.0
                            val grossUsd = (legB.amountOutHuman - 1.0) * solPrice
                            val estGasUsd = 0.00001 * solPrice
                            opps += ArbitrageOpportunity(
                                id = "sol_SOL_USDC",
                                chainId = "sol",
                                pairLabel = "SOL/USDC",
                                tokenInAddress = solMint,
                                tokenInSymbol = "SOL",
                                tokenInDecimals = 9,
                                tokenOutAddress = usdcMint,
                                tokenOutSymbol = "USDC",
                                tokenOutDecimals = 6,
                                amountInHuman = "1.0",
                                routeABuy = "Jupiter v1",
                                routeBSell = "Jupiter v1",
                                routeAOutHuman = legA.amountOutHuman,
                                routeBOutHuman = legB.amountOutHuman,
                                grossDiffUsd = grossUsd,
                                estLoanFeeUsd = 0.0,
                                estGasUsd = estGasUsd,
                                netProfitUsd = grossUsd - estGasUsd
                            )
                        }
                    }
                }
            }
            _uiState.update {
                it.copy(
                    nativePricesUsd = spot,
                    arbitrageOpps = opps.sortedByDescending { o -> o.netProfitUsd },
                    discoverScanning = false,
                    discoverError = errs.firstOrNull()?.takeIf { opps.isEmpty() }
                )
            }
        }
    }

    // ---------- Flash Real eth_call Simulation & Execution ----------
    fun simulateFlashLoan(
        chain: ChainSpec,
        lenderId: String,
        strategy: FlashStrategy,
        tokenInSymbol: String,
        tokenOutSymbol: String,
        amountHuman: String
    ) {
        val amount = amountHuman.toDoubleOrNull()?.takeIf { it > 0.0 }
        if (amount == null) {
            _uiState.update { it.copy(flashSimulation = FlashSimulationResult(false, revertReason = "Enter a valid positive borrow amount.")) }
            return
        }
        val lender = ChainRegistry.lendersForChain(chain.id).firstOrNull { it.id == lenderId }
        if (lender == null || !lender.verified) {
            _uiState.update { it.copy(flashSimulation = FlashSimulationResult(false, revertReason = "Selected lender is not verified yet.")) }
            return
        }
        val tokens = ChainRegistry.tokensForChain(chain.id)
        val tIn = tokens.firstOrNull { it.symbol.equals(tokenInSymbol, true) } ?: tokens.firstOrNull()
        val tOut = tokens.firstOrNull { it.symbol.equals(tokenOutSymbol, true) } ?: tokens.lastOrNull()
        if (tIn == null || tOut == null || tIn.address == tOut.address) {
            _uiState.update { it.copy(flashSimulation = FlashSimulationResult(false, revertReason = "Select two different verified tokens on ${chain.name}.")) }
            return
        }
        _uiState.update { it.copy(flashSimulating = true, flashSimulation = null) }
        viewModelScope.launch {
            val spot = prices.fetchNativePricesUsd()
            val amountRaw = BigDecimal.valueOf(amount).multiply(BigDecimal.TEN.pow(tIn.decimals)).toBigInteger()
            val feeBps = lender.feeBps ?: 0
            val loanFeeToken = amount * (feeBps / 10_000.0)
            val priceIn = prices.priceForSymbol(chain.id, tIn.symbol, spot) ?: 0.0
            val loanFeeUsd = loanFeeToken * priceIn
            val executorAddr = _uiState.value.executorFor(chain.id)
            val wallet = _uiState.value.activeWallet

            if (chain.family == ChainFamily.EVM && chain.id in setOf("eth", "base", "arb")) {
                val url = _uiState.value.settings.rpcUrlFor(chain)
                val q1 = aggregators.fetchParaSwapQuote(chain, tIn.address, tIn.decimals, tOut.address, tOut.decimals, amountRaw).getOrNull()
                val q2 = if (q1 != null) aggregators.fetchParaSwapQuote(chain, tOut.address, tOut.decimals, tIn.address, tIn.decimals, q1.amountOutRaw).getOrNull() else null
                val preview = if (q1 != null && q2 != null) {
                    "Quote preview: $amount ${tIn.symbol} → ${String.format(Locale.US, "%.4f", q1.amountOutHuman)} ${tOut.symbol} → ${String.format(Locale.US, "%.6f", q2.amountOutHuman)} ${tIn.symbol}"
                } else ""

                if (executorAddr.isNullOrBlank() || wallet == null) {
                    _uiState.update {
                        it.copy(
                            flashSimulating = false,
                            flashSimulation = FlashSimulationResult(
                                isSuccess = false,
                                assetSymbol = tIn.symbol,
                                loanFeeToken = loanFeeToken,
                                loanFeeUsd = loanFeeUsd,
                                routeSummary = "${strategy.label}: ${lender.name} · ${tIn.symbol}→${tOut.symbol}→${tIn.symbol}",
                                quotePreviewText = preview,
                                simulatedOnChain = false,
                                revertReason = "Deploy FlashExecutor in Wallet first to run on-chain eth_call simulation."
                            )
                        )
                    }
                    return@launch
                }

                if (q1 == null || q2 == null) {
                    _uiState.update {
                        it.copy(
                            flashSimulating = false,
                            flashSimulation = FlashSimulationResult(false, assetSymbol = tIn.symbol, revertReason = "ParaSwap route quote unavailable for this pair.")
                        )
                    }
                    return@launch
                }

                val slippageBps = (_uiState.value.settings.defaultSlippagePct * 100.0).toInt().coerceIn(5, 2500)
                val tx1 = aggregators.buildParaSwapTx(chain, q1.rawJson, slippageBps, executorAddr, ignoreChecks = true).getOrNull()
                val tx2 = aggregators.buildParaSwapTx(chain, q2.rawJson, slippageBps, executorAddr, ignoreChecks = true).getOrNull()
                if (tx1 == null || tx2 == null) {
                    _uiState.update {
                        it.copy(
                            flashSimulating = false,
                            flashSimulation = FlashSimulationResult(false, assetSymbol = tIn.symbol, quotePreviewText = preview, revertReason = "Failed to build aggregator swap calldata.")
                        )
                    }
                    return@launch
                }

                val lenderKind = when {
                    lender.id.contains("balancer") -> FlashAbi.LenderKind.BALANCER_V2
                    lender.id.contains("morpho") -> FlashAbi.LenderKind.MORPHO_BLUE
                    else -> FlashAbi.LenderKind.AAVE_V3
                }
                val minProfitRaw = if (priceIn > 0) {
                    BigDecimal.valueOf(_uiState.value.settings.minProfitUsd / priceIn)
                        .multiply(BigDecimal.TEN.pow(tIn.decimals)).toBigInteger()
                } else BigInteger.ZERO
                val steps = listOf(
                    FlashAbi.ExecutorStep(tx1.toRouter, tIn.address, tx1.approvalSpender, amountRaw, tx1.dataHex),
                    FlashAbi.ExecutorStep(tx2.toRouter, tOut.address, tx2.approvalSpender, q1.amountOutRaw, tx2.dataHex)
                )
                val runCalldata = FlashAbi.executorRun(lender.address, lenderKind, tIn.address, amountRaw, steps, minProfitRaw)
                val blockNum = evmRpc.getBlockNumber(url).getOrDefault(0L)
                val callRes = evmRpc.ethCall(url, executorAddr, runCalldata, from = wallet.evmAddress)
                if (callRes.isSuccess) {
                    val profitRaw = TradeAbi.words(callRes.getOrNull()).firstOrNull() ?: BigInteger.ZERO
                    val profitTok = profitRaw.toBigDecimal().divide(BigDecimal.TEN.pow(tIn.decimals), MathContext.DECIMAL64).toDouble()
                    val profitUsd = profitTok * priceIn
                    val gasEst = evmRpc.estimateGas(url, wallet.evmAddress, executorAddr, runCalldata).getOrDefault(BigInteger.valueOf(550_000L))
                    val gasPrice = evmRpc.getGasPrice(url).getOrDefault(BigInteger.ZERO)
                    val gasEth = gasEst.multiply(gasPrice).toBigDecimal().divide(BigDecimal.TEN.pow(18), MathContext.DECIMAL64).toDouble()
                    val gasUsd = gasEth * (spot[chain.id] ?: 0.0)
                    _uiState.update {
                        it.copy(
                            flashSimulating = false,
                            flashSimulation = FlashSimulationResult(
                                isSuccess = true,
                                grossProfitToken = profitTok + loanFeeToken,
                                grossProfitUsd = profitUsd + loanFeeUsd,
                                loanFeeToken = loanFeeToken,
                                loanFeeUsd = loanFeeUsd,
                                gasFeeToken = gasEth,
                                gasFeeUsd = gasUsd,
                                netProfitToken = profitTok,
                                netProfitUsd = profitUsd - gasUsd,
                                assetSymbol = tIn.symbol,
                                routeSummary = "${strategy.label}: ${lender.name} · eth_call passed at block #$blockNum",
                                simulatedOnChain = true,
                                simulatedBlock = blockNum,
                                executorAddress = executorAddr,
                                calldataHex = runCalldata,
                                gasLimit = gasEst,
                                quotePreviewText = preview
                            )
                        )
                    }
                } else {
                    val reason = callRes.exceptionOrNull()?.message ?: "eth_call reverted"
                    _uiState.update {
                        it.copy(
                            flashSimulating = false,
                            flashSimulation = FlashSimulationResult(
                                isSuccess = false,
                                assetSymbol = tIn.symbol,
                                loanFeeToken = loanFeeToken,
                                loanFeeUsd = loanFeeUsd,
                                routeSummary = "${strategy.label}: ${lender.name} · block #$blockNum",
                                simulatedOnChain = true,
                                simulatedBlock = blockNum,
                                executorAddress = executorAddr,
                                quotePreviewText = preview,
                                revertReason = reason
                            )
                        )
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        flashSimulating = false,
                        flashSimulation = FlashSimulationResult(
                            isSuccess = false,
                            assetSymbol = tIn.symbol,
                            revertReason = "On-chain eth_call flash execution is enabled for Ethereum, Base, and Arbitrum in v2.0.0."
                        )
                    )
                }
            }
        }
    }

    fun executeSimulatedFlash(chainId: String) {
        val sim = _uiState.value.flashSimulation ?: return
        val wallet = _uiState.value.activeWallet ?: return
        val pk = vault.getPrivateKey(wallet.id) ?: return
        if (!sim.simulatedOnChain || !sim.isSuccess || sim.executorAddress.isBlank() || sim.calldataHex.isBlank()) {
            return
        }
        val chain = ChainRegistry.chainById(chainId)
        val url = _uiState.value.settings.rpcUrlFor(chain)
        _uiState.update { it.copy(flashExecuting = true) }
        viewModelScope.launch {
            val currentBlock = evmRpc.getBlockNumber(url).getOrDefault(sim.simulatedBlock)
            if (sim.simulatedBlock > 0L && (currentBlock - sim.simulatedBlock) > 2L) {
                _uiState.update {
                    it.copy(
                        flashExecuting = false,
                        flashSimulation = sim.copy(isSuccess = false, revertReason = "State moved >2 blocks (#${sim.simulatedBlock} → #$currentBlock). Tap Simulate again.")
                    )
                }
                return@launch
            }
            when (val tx = evmRpc.sendSignedTransaction(chain, url, pk, wallet.evmAddress, sim.executorAddress, sim.calldataHex, BigInteger.ZERO, sim.gasLimit.takeIf { it.signum() > 0 })) {
                is EvmTxResult.Sent -> {
                    appendActivity(wallet.id, chainId, "Flash Loan", sim.routeSummary, TxStatus.PENDING, tx.txHash, "${chain.explorerBaseUrl}/tx/${tx.txHash}")
                    _uiState.update { it.copy(flashExecuting = false, walletActionMessage = "Flash tx sent: ${tx.txHash.take(14)}…", selectedTab = AppTab.ACTIVITY) }
                }
                is EvmTxResult.Error -> {
                    _uiState.update { it.copy(flashExecuting = false, flashSimulation = sim.copy(isSuccess = false, revertReason = tx.message)) }
                }
            }
        }
    }

    // ---------- Positions (Aave v3 / Spark reads + plain actions) ----------
    fun refreshPositions() {
        val wallet = _uiState.value.activeWallet ?: return
        val settings = _uiState.value.settings
        _uiState.update { it.copy(positionsLoading = true, positionsStatus = null) }
        viewModelScope.launch {
            val found = mutableListOf<LendingPosition>()
            ChainRegistry.CHAINS.filter { it.id in settings.enabledChainIds && it.family == ChainFamily.EVM }.forEach { ch ->
                val url = settings.rpcUrlFor(ch)
                val pools = ChainRegistry.aavePoolsForChain(ch.id)
                if (pools.isEmpty()) return@forEach
                val calls = pools.map { it.address to FlashAbi.aaveGetUserAccountData(wallet.evmAddress) }
                val res = evmRpc.ethCallBatch(url, calls).getOrNull().orEmpty()
                pools.forEachIndexed { idx, pool ->
                    val data = FlashAbi.decodeAaveUserAccountData(res.getOrNull(idx)) ?: return@forEachIndexed
                    if (data.totalCollateralUsd > 0.01 || data.totalDebtUsd > 0.01) {
                        found += LendingPosition(
                            id = "${ch.id}_${pool.id}",
                            chainId = ch.id,
                            protocol = pool.name,
                            poolAddress = pool.address,
                            totalCollateralUsd = data.totalCollateralUsd,
                            totalDebtUsd = data.totalDebtUsd,
                            availableBorrowsUsd = data.availableBorrowsUsd,
                            currentLiquidationThresholdPct = data.currentLiquidationThresholdPct,
                            ltvPct = data.ltvPct,
                            healthFactor = data.healthFactor
                        )
                    }
                }
            }
            _uiState.update {
                it.copy(
                    positions = found,
                    positionsLoading = false,
                    positionsStatus = if (found.isEmpty()) "No active Aave v3 or Spark positions found for this wallet." else null
                )
            }
        }
    }

    fun sendPlainLendingAction(chainId: String, poolAddress: String, action: String, assetAddress: String, amountHuman: String, decimals: Int) {
        val wallet = _uiState.value.activeWallet ?: return
        val pk = vault.getPrivateKey(wallet.id) ?: return
        val chain = ChainRegistry.chainById(chainId)
        val url = _uiState.value.settings.rpcUrlFor(chain)
        val amountRaw = amountHuman.toBigDecimalOrNull()?.multiply(BigDecimal.TEN.pow(decimals))?.toBigInteger() ?: return
        _uiState.update { it.copy(positionsStatus = "Sending $action…") }
        viewModelScope.launch {
            if (action == "Supply" || action == "Repay") {
                evmRpc.sendSignedTransaction(chain, url, pk, wallet.evmAddress, assetAddress, TradeAbi.erc20Approve(poolAddress, amountRaw))
            }
            val data = when (action) {
                "Supply" -> FlashAbi.aaveSupply(assetAddress, amountRaw, wallet.evmAddress)
                "Withdraw" -> FlashAbi.aaveWithdraw(assetAddress, amountRaw, wallet.evmAddress)
                "Borrow" -> FlashAbi.aaveBorrow(assetAddress, amountRaw, 2, 0, wallet.evmAddress)
                else -> FlashAbi.aaveRepay(assetAddress, amountRaw, 2, wallet.evmAddress)
            }
            when (val tx = evmRpc.sendSignedTransaction(chain, url, pk, wallet.evmAddress, poolAddress, data)) {
                is EvmTxResult.Sent -> {
                    appendActivity(wallet.id, chainId, action, "$action $amountHuman", TxStatus.PENDING, tx.txHash, "${chain.explorerBaseUrl}/tx/${tx.txHash}")
                    _uiState.update { it.copy(positionsStatus = "$action sent: ${tx.txHash.take(14)}…") }
                }
                is EvmTxResult.Error -> _uiState.update { it.copy(positionsStatus = "Failed: ${tx.message}") }
            }
        }
    }

    // ---------- Wallet plain send (Native + ERC-20) & Swap (Robinhood v4 + ParaSwap/KyberSwap) ----------
    fun sendEvmAsset(chainId: String, tokenAddressOrBlank: String, toAddress: String, amountHuman: String) {
        val wallet = _uiState.value.activeWallet ?: return
        val pk = vault.getPrivateKey(wallet.id) ?: return
        if (!EvmCrypto.isValidAddress(toAddress)) {
            _uiState.update { it.copy(walletActionMessage = "Invalid destination address.") }
            return
        }
        val chain = ChainRegistry.chainById(chainId)
        val url = _uiState.value.settings.rpcUrlFor(chain)
        val amtBd = amountHuman.toBigDecimalOrNull()
        if (amtBd == null || amtBd.signum() <= 0) {
            _uiState.update { it.copy(walletActionMessage = "Enter a valid positive amount.") }
            return
        }
        _uiState.update { it.copy(walletBusy = true, walletActionMessage = null) }
        viewModelScope.launch {
            val isNative = tokenAddressOrBlank.isBlank() || tokenAddressOrBlank.equals(TradeAbi.ZERO, true)
            val result = if (isNative) {
                val wei = amtBd.multiply(BigDecimal.TEN.pow(chain.nativeDecimals)).toBigInteger()
                evmRpc.sendSignedTransaction(chain, url, pk, wallet.evmAddress, toAddress, "0x", wei)
            } else {
                val dec = TradeAbi.words(evmRpc.ethCall(url, tokenAddressOrBlank, TradeAbi.erc20Decimals()).getOrNull())
                    .firstOrNull()?.toInt()?.coerceIn(0, 36) ?: 18
                val raw = amtBd.multiply(BigDecimal.TEN.pow(dec)).toBigInteger()
                evmRpc.sendSignedTransaction(chain, url, pk, wallet.evmAddress, tokenAddressOrBlank, TradeAbi.erc20Transfer(toAddress, raw))
            }
            when (result) {
                is EvmTxResult.Sent -> {
                    val label = if (isNative) chain.nativeSymbol else "ERC-20"
                    appendActivity(wallet.id, chainId, "Send $label", "Sent $amountHuman $label", TxStatus.PENDING, result.txHash, "${chain.explorerBaseUrl}/tx/${result.txHash}")
                    _uiState.update { it.copy(walletBusy = false, walletActionMessage = "Sent: ${result.txHash.take(14)}…") }
                    refreshBalances()
                }
                is EvmTxResult.Error -> _uiState.update { it.copy(walletBusy = false, walletActionMessage = "Send failed: ${result.message}") }
            }
        }
    }

    fun quoteWalletSwap(chainId: String, tokenInInput: String, tokenOutInput: String, amountHuman: String) {
        val chain = ChainRegistry.chainById(chainId)
        val tokens = ChainRegistry.tokensForChain(chainId) + _uiState.value.customTokens.filter { it.chainId == chainId }
        val tIn = tokens.firstOrNull { it.symbol.equals(tokenInInput, true) || it.address.equals(tokenInInput, true) }
        val tOut = tokens.firstOrNull { it.symbol.equals(tokenOutInput, true) || it.address.equals(tokenOutInput, true) }
        val amt = amountHuman.toBigDecimalOrNull()
        if (tIn == null || tOut == null || amt == null || amt.signum() <= 0) {
            _uiState.update { it.copy(walletActionMessage = "Pick two valid tokens and enter a positive amount.") }
            return
        }
        val raw = amt.multiply(BigDecimal.TEN.pow(tIn.decimals)).toBigInteger()
        _uiState.update { it.copy(walletBusy = true, walletSwapQuote = null, walletActionMessage = null) }
        viewModelScope.launch {
            val res = when {
                chain.family == ChainFamily.SOLANA -> aggregators.fetchJupiterQuote(tIn.address, tOut.address, raw, tOut.decimals)
                chain.id == "rh" -> runCatching {
                    val url = _uiState.value.settings.rpcUrlFor(chain)
                    val route = swapEngine.findHooklessV4Route(url, tIn.address, tOut.address, raw, 100) { it.take(6) }
                    SwapQuoteResult(
                        provider = "Uniswap v4 (${route.routeLabel})",
                        amountOutRaw = route.quotedOutWei,
                        amountOutHuman = route.quotedOutWei.toBigDecimal().divide(BigDecimal.TEN.pow(tOut.decimals), MathContext.DECIMAL64).toDouble(),
                        routerTarget = TradeAbi.UNIVERSAL_ROUTER
                    )
                }
                else -> aggregators.fetchParaSwapQuote(chain, tIn.address, tIn.decimals, tOut.address, tOut.decimals, raw)
            }
            res.fold(
                onSuccess = { q -> _uiState.update { it.copy(walletBusy = false, walletSwapQuote = q) } },
                onFailure = { e -> _uiState.update { it.copy(walletBusy = false, walletActionMessage = "Quote failed: ${e.message}") } }
            )
        }
    }

    fun executeWalletSwap(chainId: String, tokenInInput: String, tokenOutInput: String, amountHuman: String) {
        val wallet = _uiState.value.activeWallet ?: return
        val pk = vault.getPrivateKey(wallet.id) ?: return
        val chain = ChainRegistry.chainById(chainId)
        val tokens = ChainRegistry.tokensForChain(chainId) + _uiState.value.customTokens.filter { it.chainId == chainId }
        val tIn = tokens.firstOrNull { it.symbol.equals(tokenInInput, true) || it.address.equals(tokenInInput, true) }
        val tOut = tokens.firstOrNull { it.symbol.equals(tokenOutInput, true) || it.address.equals(tokenOutInput, true) }
        val amt = amountHuman.toBigDecimalOrNull()
        if (tIn == null || tOut == null || amt == null || amt.signum() <= 0) return
        val raw = amt.multiply(BigDecimal.TEN.pow(tIn.decimals)).toBigInteger()
        val url = _uiState.value.settings.rpcUrlFor(chain)
        _uiState.update { it.copy(walletBusy = true, walletActionMessage = "Building & signing swap…") }
        viewModelScope.launch {
            val result: EvmTxResult = when {
                chain.id == "rh" -> runCatching {
                    val route = swapEngine.findHooklessV4Route(url, tIn.address, tOut.address, raw, 100) { it.take(6) }
                    swapEngine.executeV4Swap(chain, url, pk, wallet.evmAddress, route)
                }.getOrElse { EvmTxResult.Error(it.message ?: "Uniswap v4 swap failed") }
                chain.family == ChainFamily.EVM -> runCatching {
                    val q = _uiState.value.walletSwapQuote ?: aggregators.fetchParaSwapQuote(chain, tIn.address, tIn.decimals, tOut.address, tOut.decimals, raw).getOrThrow()
                    val tx = aggregators.buildParaSwapTx(chain, q.rawJson, 100, wallet.evmAddress, ignoreChecks = false).getOrThrow()
                    if (!tIn.address.equals(TradeAbi.ZERO, true)) {
                        val allowance = TradeAbi.words(evmRpc.ethCall(url, tIn.address, TradeAbi.erc20Allowance(wallet.evmAddress, tx.approvalSpender)).getOrNull()).firstOrNull() ?: BigInteger.ZERO
                        if (allowance < raw) {
                            evmRpc.sendSignedTransaction(chain, url, pk, wallet.evmAddress, tIn.address, TradeAbi.erc20Approve(tx.approvalSpender, raw))
                        }
                    }
                    evmRpc.sendSignedTransaction(chain, url, pk, wallet.evmAddress, tx.toRouter, tx.dataHex, tx.valueWei)
                }.getOrElse { EvmTxResult.Error(it.message ?: "Aggregator swap failed") }
                else -> EvmTxResult.Error("Direct swap execution is enabled on EVM chains; Solana/Sui TX assembly pending.")
            }
            when (result) {
                is EvmTxResult.Sent -> {
                    appendActivity(wallet.id, chainId, "Swap ${tIn.symbol}→${tOut.symbol}", "Swapped $amountHuman ${tIn.symbol} for ${tOut.symbol}", TxStatus.PENDING, result.txHash, "${chain.explorerBaseUrl}/tx/${result.txHash}")
                    _uiState.update { it.copy(walletBusy = false, walletActionMessage = "Swap sent: ${result.txHash.take(14)}…") }
                    refreshBalances()
                }
                is EvmTxResult.Error -> _uiState.update { it.copy(walletBusy = false, walletActionMessage = "Swap failed: ${result.message}") }
            }
        }
    }

    // ---------- Activity & Receipt Polling ----------
    fun refreshPendingReceipts() {
        val pending = _uiState.value.activity.filter { it.status == TxStatus.PENDING }
        if (pending.isEmpty()) return
        viewModelScope.launch {
            val updated = _uiState.value.activity.map { rec ->
                if (rec.status != TxStatus.PENDING) return@map rec
                val ch = ChainRegistry.chainById(rec.chainId)
                val url = _uiState.value.settings.rpcUrlFor(ch)
                if (ch.family == ChainFamily.EVM) {
                    val r = evmRpc.getTransactionReceipt(url, rec.txHash).getOrNull() ?: return@map rec
                    val gasEth = r.gasUsed.multiply(r.effectiveGasPrice).toBigDecimal()
                        .divide(BigDecimal.TEN.pow(18), MathContext.DECIMAL64).toDouble()
                    if (rec.strategyOrAction == "Deploy FlashExecutor" && r.contractAddress != null) {
                        val map = _uiState.value.executorsByChain + ("${rec.walletId}_${rec.chainId}" to r.contractAddress)
                        prefs.saveExecutors(map)
                        _uiState.update { it.copy(executorsByChain = map) }
                    }
                    rec.copy(
                        status = if (r.statusOk) TxStatus.CONFIRMED else TxStatus.FAILED,
                        gasPaidLabel = String.format(Locale.US, "%.6f %s", gasEth, ch.nativeSymbol)
                    )
                } else rec
            }
            prefs.saveActivity(updated)
            _uiState.update { it.copy(activity = updated) }
        }
    }

    private fun appendActivity(
        walletId: String,
        chainId: String,
        action: String,
        summary: String,
        status: TxStatus,
        txHash: String,
        explorerUrl: String
    ) {
        val rec = ActivityRecord(
            id = UUID.randomUUID().toString(),
            walletId = walletId,
            chainId = chainId,
            strategyOrAction = action,
            summary = summary,
            status = status,
            txHash = txHash,
            explorerUrl = explorerUrl
        )
        val next = listOf(rec) + _uiState.value.activity
        prefs.saveActivity(next)
        _uiState.update { it.copy(activity = next) }
    }
}
