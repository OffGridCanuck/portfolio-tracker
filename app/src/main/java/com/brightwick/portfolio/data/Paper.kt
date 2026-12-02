package com.brightwick.portfolio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** One simulated trade. price is per share in the security's own currency. */
data class PaperTrade(
    val id: String,
    val ticker: Ticker,
    val name: String,
    val buy: Boolean,
    val qty: Double,
    val price: Double,
    val currency: String,
    val time: Long,
) {
    val date: LocalDate get() = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("t", ticker.toJson()).put("n", name).put("b", buy)
        .put("q", qty).put("p", price).put("c", currency).put("time", time)

    companion object {
        fun fromJson(o: JSONObject) = PaperTrade(
            o.getString("id"), Ticker.fromJson(o.getJSONObject("t")), o.optString("n"), o.optBoolean("b", true),
            o.getDouble("q"), o.getDouble("p"), o.optString("c", "CAD"), o.getLong("time"),
        )
    }
}

data class PaperAccount(val id: String, val name: String, val created: Long, val trades: List<PaperTrade>) {
    fun toJson(): JSONObject {
        val a = JSONArray(); trades.forEach { a.put(it.toJson()) }
        return JSONObject().put("id", id).put("name", name).put("created", created).put("trades", a)
    }

    companion object {
        fun new(name: String) = PaperAccount(UUID.randomUUID().toString(), name, System.currentTimeMillis(), emptyList())
        fun fromJson(o: JSONObject): PaperAccount {
            val a = o.optJSONArray("trades") ?: JSONArray()
            return PaperAccount(
                o.getString("id"), o.optString("name", "Paper account"), o.optLong("created"),
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { t -> runCatching { PaperTrade.fromJson(t) }.getOrNull() } },
            )
        }
    }
}

/**
 * A paper position worked out from its trades with the average-cost method (as Canadian ACB works):
 * buys add to cost, sells remove cost at the average and book a realized gain or loss.
 */
data class PaperPosition(
    val ticker: Ticker,
    val name: String,
    val currency: String,
    val units: Double,
    val costNative: Double,
    val realizedNative: Double,
    /** Shares held on each date a buy or sell happened, oldest first: used to credit distributions. */
    val unitsTimeline: List<Pair<LocalDate, Double>>,
) {
    val avgCost: Double? get() = if (units > 0) costNative / units else null
}

fun paperPositions(trades: List<PaperTrade>): List<PaperPosition> =
    trades.sortedBy { it.time }.groupBy { it.ticker.id }.map { (_, ts) ->
        var units = 0.0; var cost = 0.0; var realized = 0.0
        val timeline = mutableListOf<Pair<LocalDate, Double>>()
        for (t in ts) {
            if (t.buy) {
                units += t.qty; cost += t.qty * t.price
            } else {
                val q = minOf(t.qty, units)
                val avg = if (units > 0) cost / units else 0.0
                realized += q * (t.price - avg)
                cost -= q * avg; units -= q
                if (units < 1e-9) { units = 0.0; cost = 0.0 }
            }
            timeline += t.date to units
        }
        val last = ts.last()
        PaperPosition(last.ticker, ts.firstOrNull { it.name.isNotBlank() }?.name ?: last.ticker.display, last.currency, units, cost, realized, timeline)
    }

/** A search hit from Yahoo's symbol lookup. */
data class SecurityHit(val ticker: Ticker, val symbol: String, val name: String, val exchange: String, val type: String)

object SecuritySearch {
    // Yahoo exchange codes -> our venue. Anything else is treated as U.S.
    private val canada = mapOf("TOR" to "TO", "NEO" to "NE", "VAN" to "V", "CNQ" to "CN")

    suspend fun search(q: String): List<SecurityHit> = withContext(Dispatchers.IO) {
        if (q.isBlank()) return@withContext emptyList()
        val url = "https://query1.finance.yahoo.com/v1/finance/search?q=${URLEncoder.encode(q.trim(), "UTF-8")}" +
            "&quotesCount=15&newsCount=0&listsCount=0&enableFuzzyQuery=false"
        val quotes = JSONObject(Http.get(url)).optJSONArray("quotes") ?: return@withContext emptyList()
        (0 until quotes.length()).mapNotNull { i ->
            val o = quotes.optJSONObject(i) ?: return@mapNotNull null
            val type = o.optString("quoteType")
            if (type !in setOf("EQUITY", "ETF", "MUTUALFUND")) return@mapNotNull null
            val sym = o.optString("symbol").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val exch = o.optString("exchange")
            val venue = canada[exch]
            val base = sym.substringBefore('.').replace('-', '.')
            val ticker = if (venue != null) Ticker(base, "CA", venue) else if (sym.contains('.')) return@mapNotNull null else Ticker(base, "US")
            SecurityHit(ticker, sym, o.optString("longname").ifBlank { o.optString("shortname") }, o.optString("exchDisp", exch), type)
        }
    }
}

/** What the Compare page shows for one account, real or paper. Money in CAD. */
data class AccountSummary(
    val key: String,
    val name: String,
    val kind: String,
    val invested: Double,
    val value: Double,
    val dividends: Double,
    val realized: Double = 0.0,
) {
    val priceReturn: Double get() = value - invested
    val totalReturn: Double get() = priceReturn + dividends + realized
    val priceReturnPct: Double? get() = if (invested > 0) priceReturn / invested * 100 else null
    val totalReturnPct: Double? get() = if (invested > 0) totalReturn / invested * 100 else null
}
