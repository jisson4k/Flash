package com.nabil.ponslauncher.crypto

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SolanaSignatureStatus(
    val confirmed: Boolean,
    val err: String?
)

/**
 * Solana JSON-RPC client (slot, balance, executable program verification, signature status).
 */
class SolanaRpcClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMedia = "application/json".toMediaType()

    private suspend fun rpcCall(rpcUrl: String, method: String, params: JSONArray): Result<JSONObject> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", 1)
                    put("method", method)
                    put("params", params)
                }
                val req = Request.Builder()
                    .url(rpcUrl)
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .header("User-Agent", "PonsFlash/2.0 (Android)")
                    .build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val obj = JSONObject(body)
                    if (obj.has("error") && !obj.isNull("error")) {
                        error(obj.getJSONObject("error").optString("message", "Solana RPC error"))
                    }
                    obj
                }
            }
        }

    suspend fun getSlot(rpcUrl: String): Result<Long> =
        rpcCall(rpcUrl, "getSlot", JSONArray()).map { it.optLong("result") }

    suspend fun getBalanceLamports(rpcUrl: String, pubkey: String): Result<Long> =
        rpcCall(rpcUrl, "getBalance", JSONArray().put(pubkey)).map {
            it.optJSONObject("result")?.optLong("value") ?: 0L
        }

    suspend fun isProgramExecutable(rpcUrl: String, programId: String): Result<Boolean> {
        val params = JSONArray()
            .put(programId)
            .put(JSONObject().put("encoding", "base64"))
        return rpcCall(rpcUrl, "getAccountInfo", params).map {
            it.optJSONObject("result")?.optJSONObject("value")?.optBoolean("executable") == true
        }
    }

    suspend fun getSignatureStatus(rpcUrl: String, signature: String): Result<SolanaSignatureStatus?> {
        val params = JSONArray().put(JSONArray().put(signature))
        return rpcCall(rpcUrl, "getSignatureStatuses", params).map { obj ->
            val arr = obj.optJSONObject("result")?.optJSONArray("value") ?: return@map null
            val valObj = arr.optJSONObject(0) ?: return@map null
            val err = if (valObj.isNull("err")) null else valObj.opt("err")?.toString()
            val conf = valObj.optString("confirmationStatus")
            SolanaSignatureStatus(
                confirmed = conf == "confirmed" || conf == "finalized",
                err = err
            )
        }
    }
}
