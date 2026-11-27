package com.brightwick.portfolio.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    class HttpError(val code: Int, val body: String) : Exception("HTTP $code: ${body.take(300)}")

    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val b = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 16) PortfolioTracker/1.0")
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw HttpError(r.code, body)
            return body
        }
    }
}

/**
 * Read-only SnapTrade Personal client. Requests are signed with HMAC-SHA256 of the
 * canonical JSON {"content":null,"path":...,"query":...} using the consumer key,
 * Base64-encoded into the Signature header. The consumer key itself is never sent.
 */
class SnapTrade(
    private val clientId: String,
    private val consumerKey: String,
    private val userId: String?,
    private val userSecret: String?,
    private val log: (String, String) -> Unit,
) {
    private val base = "https://api.snaptrade.com"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun jsonEscape(s: String) = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
        }
    }

    fun sign(path: String, query: String): String {
        val payload = "{\"content\":null,\"path\":\"${jsonEscape(path)}\",\"query\":\"${jsonEscape(query)}\"}"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(consumerKey.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return Base64.encodeToString(mac.doFinal(payload.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun get(path: String, extra: List<Pair<String, String>> = emptyList()): String {
        val params = mutableListOf("clientId" to clientId, "timestamp" to (System.currentTimeMillis() / 1000).toString())
        if (!userId.isNullOrBlank() && !userSecret.isNullOrBlank()) {
            params += "userId" to userId; params += "userSecret" to userSecret
        }
        params += extra
        val query = params.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        val body = Http.get("$base$path?$query", mapOf("Signature" to sign(path, query), "Accept" to "application/json"))
        log(path.replace(Regex("/accounts/[^/]+/"), "/accounts/{id}/"), body)
        return body
    }

    suspend fun accounts(): List<Account> = withContext(Dispatchers.IO) {
        listFrom(get("/accounts/all"), "results", "accounts", "data").mapNotNull { a ->
            val id = a.str("id") ?: return@mapNotNull null
            val kind = a.str("kind")
            if (kind != null && !kind.equals("investment", true) && !kind.equals("brokerage", true)) return@mapNotNull null
            val name = a.str("name", "meta.type", "raw_type", "number") ?: "Account"
            val inst = a.str("institution_name")
            Account(id, if (inst != null && !name.contains(inst, true)) name else name)
        }
    }

    suspend fun positions(accountId: String): List<Position> = withContext(Dispatchers.IO) {
        listFrom(get("/accounts/$accountId/positions/all"), "results", "positions", "data").mapNotNull { p ->
            val kind = p.str("instrument.kind", "kind")
            if (kind != null && (kind.contains("cash", true) || kind.contains("option", true))) return@mapNotNull null
            val raw = p.str(
                "instrument.symbol", "instrument.raw_symbol", "symbol.symbol.symbol", "symbol.symbol.raw_symbol",
                "symbol.symbol", "symbol.raw_symbol", "symbol", "ticker",
            ) ?: return@mapNotNull null
            val units = p.num("units", "quantity", "fractional_units", "shares") ?: return@mapNotNull null
            if (units == 0.0) return@mapNotNull null
            val currency = p.str(
                "currency.code", "currency", "instrument.currency.code", "instrument.currency",
                "symbol.symbol.currency.code", "symbol.currency.code",
            ) ?: "CAD"
            val exchange = p.str(
                "instrument.exchange.code", "instrument.exchange.mic_code", "instrument.exchange", "instrument.mic_code",
                "symbol.symbol.exchange.code", "symbol.symbol.exchange.mic_code", "symbol.exchange.code", "exchange",
            )
            // In positions/all, "cost_basis" is the average cost PER SHARE (e.g. 16.67 for a $16.20 ETF),
            // in the position's currency. Only "book_value"/"total_cost" are totals.
            var avg = p.num("average_purchase_price", "cost_basis", "average_cost", "avg_cost", "cost_basis_per_share")
            if (avg == null) p.num("book_value", "total_cost")?.let { avg = it / units }
            Position(
                accountId = accountId,
                ticker = Ticker.parse(raw, exchange, currency),
                name = p.str("instrument.description", "instrument.name", "symbol.symbol.description",
                    "symbol.description", "description", "name") ?: raw,
                units = units,
                avgCost = avg,
                currency = currency.uppercase(),
                brokerPrice = p.num("price", "last_price", "market_price"),
            )
        }
    }

    /** All dividend payments for an account since it opened, paging through the transactions endpoint. */
    suspend fun dividends(accountId: String): List<Dividend> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Dividend>()
        var offset = 0
        val end = LocalDate.now().plusDays(1).toString()
        while (true) {
            val page = listFrom(
                get("/accounts/$accountId/transactions", listOf(
                    "startDate" to "2000-01-01", "endDate" to end, "type" to "DIVIDEND",
                    "offset" to offset.toString(), "limit" to "1000",
                )),
                "data", "results", "transactions", "activities",
            )
            for (t in page) {
                val type = t.str("type", "activity_type").orEmpty()
                if (!type.contains("DIV", true)) continue
                val amount = t.num("amount", "net_amount", "value") ?: continue
                val raw = t.str("instrument.symbol", "symbol.symbol", "symbol.raw_symbol", "symbol", "ticker")
                val cur = t.str("currency.code", "currency") ?: "CAD"
                val ex = t.str("instrument.exchange.code", "symbol.exchange.code", "exchange")
                out += Dividend(
                    accountId, raw?.let { Ticker.parse(it, ex, cur).id }, amount, cur.uppercase(),
                    (t.str("trade_date", "settlement_date", "date") ?: "").take(10),
                )
            }
            if (page.size < 1000) break
            offset += page.size
        }
        out
    }
}
