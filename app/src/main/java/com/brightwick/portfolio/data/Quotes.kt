package com.brightwick.portfolio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Something that can price a symbol. Keys in results are the symbol strings passed in. */
interface QuoteProvider {
    val name: String
    /** Symbols one refresh can cover per minute; Int.MAX_VALUE if no limit. */
    val perMinute: Int
    fun symbolFor(t: Ticker): String
    /** Symbol for the USD->CAD exchange rate. */
    val fxSymbol: String
    val macro: List<MacroItem>
    suspend fun quotes(symbols: List<String>): Map<String, Quote>
    suspend fun history(symbol: String, range: Range): List<Pt>
}

/** Market-wide extras shown on the Markets tab. */
data class MacroItem(val label: String, val symbol: String, val decimals: Int = 2, val suffix: String = "")

/**
 * Yahoo Finance's public chart endpoint. No key, covers TSX and U.S., but it is
 * unofficial: Yahoo can change or block it at any time.
 */
class YahooProvider : QuoteProvider {
    override val name = "Yahoo Finance (unofficial)"
    override val perMinute = Int.MAX_VALUE
    override fun symbolFor(t: Ticker) = t.yahoo
    override val fxSymbol = "CAD=X"

    override val macro = listOf(
        MacroItem("USD/CAD", "CAD=X", 4), MacroItem("Gold (USD/oz)", "GC=F"),
        MacroItem("WTI oil (USD)", "CL=F"), MacroItem("Bitcoin (CAD)", "BTC-CAD", 0),
        MacroItem("U.S. 10Y yield", "^TNX", 2, "%"), MacroItem("Natural gas (USD)", "NG=F", 3),
    )

    private fun chartOnce(symbol: String, range: String, interval: String, extra: String = ""): JSONObject {
        val s = URLEncoder.encode(symbol, "UTF-8")
        val body = Http.get("https://query1.finance.yahoo.com/v8/finance/chart/$s?range=$range&interval=$interval&includePrePost=false$extra")
        val res = JSONObject(body).getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        if (res.getJSONObject("meta").num("regularMarketPrice") == null) throw Exception("No price for $symbol")
        return res
    }

    /**
     * Canadian listings can live on the TSX (.TO), TSX Venture (.V), Cboe Canada/NEO (.NE) or CSE (.CN).
     * If the first suffix fails, try the others and remember which one worked.
     */
    private fun chart(symbol: String, range: String, interval: String, extra: String = ""): JSONObject {
        alias[symbol]?.let { return chartOnce(it, range, interval, extra) }
        try {
            return chartOnce(symbol, range, interval, extra)
        } catch (e: Exception) {
            val m = Regex("^(.+)\\.(TO|V|NE|CN)$").find(symbol) ?: throw e
            val (b, suf) = m.destructured
            for (alt in listOf("TO", "NE", "V", "CN").filter { it != suf }) {
                val res = runCatching { chartOnce("$b.$alt", range, interval, extra) }.getOrNull() ?: continue
                alias[symbol] = "$b.$alt"
                return res
            }
            throw e
        }
    }

    private val alias = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Distribution history (about 3 years) for one symbol, e.g. "QDAY.NE". */
    suspend fun dividendInfo(symbol: String): DivInfo = withContext(Dispatchers.IO) {
        DivInfo.fromYahoo(chart(symbol, "3y", "1mo", "&events=div"))
    }

    override suspend fun quotes(symbols: List<String>): Map<String, Quote> = withContext(Dispatchers.IO) {
        val gate = Semaphore(6)
        coroutineScope {
            symbols.distinct().map { sym ->
                async {
                    gate.withPermit {
                        runCatching {
                            val m = chart(sym, "1d", "5m").getJSONObject("meta")
                            sym to Quote(
                                price = m.getDouble("regularMarketPrice"),
                                prevClose = m.num("chartPreviousClose", "previousClose"),
                                high52 = m.num("fiftyTwoWeekHigh"), low52 = m.num("fiftyTwoWeekLow"),
                                currency = m.str("currency"), name = m.str("shortName", "longName"),
                            )
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull().toMap()
        }
    }

    override suspend fun history(symbol: String, range: Range): List<Pt> = withContext(Dispatchers.IO) {
        val (r, i) = when (range) {
            Range.D1 -> "1d" to "5m"
            Range.W1 -> "5d" to "30m"
            Range.M1 -> "1mo" to "1d"
            Range.M3 -> "3mo" to "1d"
            Range.Y1 -> "1y" to "1d"
            Range.ALL -> "max" to "1wk"
        }
        val res = chart(symbol, r, i)
        val ts = res.optJSONArray("timestamp") ?: return@withContext emptyList()
        val closes = res.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close")
        (0 until ts.length()).mapNotNull { k ->
            if (closes.isNull(k)) null else Pt(ts.getLong(k), closes.getDouble(k))
        }
    }
}

/**
 * Twelve Data. Official API with a free key: live U.S. stocks, forex and crypto.
 * Canadian listings need a paid plan; the free plan allows 8 symbols a minute.
 */
class TwelveDataProvider(private val apiKey: String) : QuoteProvider {
    override val name = "Twelve Data"
    override val perMinute = 8
    override fun symbolFor(t: Ticker) = t.twelve
    override val fxSymbol = "USD/CAD"

    override val macro = listOf(
        MacroItem("USD/CAD", "USD/CAD", 4), MacroItem("Gold (USD/oz)", "XAU/USD"),
        MacroItem("Bitcoin (CAD)", "BTC/CAD", 0), MacroItem("Ethereum (CAD)", "ETH/CAD", 0),
    )

    private fun url(path: String, params: List<Pair<String, String>>) =
        "https://api.twelvedata.com/$path?" + (params + ("apikey" to apiKey))
            .joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    private fun parseQuote(o: JSONObject): Quote? {
        if (o.optString("status") == "error") return null
        val price = o.num("close") ?: return null
        return Quote(
            price = price, prevClose = o.num("previous_close"),
            high52 = o.num("fifty_two_week.high"), low52 = o.num("fifty_two_week.low"),
            currency = o.str("currency"), name = o.str("name"),
        )
    }

    override suspend fun quotes(symbols: List<String>): Map<String, Quote> = withContext(Dispatchers.IO) {
        val syms = symbols.distinct()
        if (syms.isEmpty()) return@withContext emptyMap()
        val body = JSONObject(Http.get(url("quote", listOf("symbol" to syms.joinToString(",")))))
        if (body.optString("status") == "error" && syms.size > 1) throw Exception(body.optString("message"))
        if (syms.size == 1) {
            parseQuote(body)?.let { mapOf(syms[0] to it) } ?: emptyMap()
        } else {
            syms.mapNotNull { s -> body.optJSONObject(s)?.let(::parseQuote)?.let { s to it } }.toMap()
        }
    }

    override suspend fun history(symbol: String, range: Range): List<Pt> = withContext(Dispatchers.IO) {
        val (interval, size) = when (range) {
            Range.D1 -> "5min" to 80
            Range.W1 -> "30min" to 70
            Range.M1 -> "1day" to 23
            Range.M3 -> "1day" to 65
            Range.Y1 -> "1day" to 252
            Range.ALL -> "1month" to 300
        }
        val body = JSONObject(Http.get(url("time_series", listOf(
            "symbol" to symbol, "interval" to interval, "outputsize" to size.toString(), "timezone" to "America/New_York",
        ))))
        val values = body.optJSONArray("values") ?: return@withContext emptyList()
        val zone = ZoneId.of("America/New_York")
        val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        (0 until values.length()).mapNotNull { k ->
            val v = values.getJSONObject(k)
            val d = v.optString("datetime")
            val close = v.num("close") ?: return@mapNotNull null
            val epoch = runCatching {
                if (d.length > 10) LocalDateTime.parse(d, dt).atZone(zone).toEpochSecond()
                else LocalDate.parse(d).atStartOfDay(zone).toEpochSecond()
            }.getOrNull() ?: return@mapNotNull null
            Pt(epoch, close)
        }.sortedBy { it.t }
    }
}
