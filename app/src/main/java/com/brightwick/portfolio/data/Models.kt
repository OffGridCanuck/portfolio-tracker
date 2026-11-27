package com.brightwick.portfolio.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * A tradable symbol. market = "CA" or "US". For Canadian listings, venue is the
 * exchange: "TO" (TSX), "V" (TSX Venture), "NE" (Cboe Canada / NEO) or "CN" (CSE).
 * The id ignores the venue so holdings and dividends still match if it changes.
 */
data class Ticker(val base: String, val market: String, val venue: String = "TO") {
    val id: String get() = "$base:$market"
    val display: String get() = base
    val yahoo: String
        get() {
            val b = base.replace('.', '-')
            return if (market == "CA") "$b.$venue" else b
        }
    val twelve: String
        get() = if (market != "CA") base else "$base:" + when (venue) {
            "V" -> "TSXV"
            "NE" -> "NEO"
            "CN" -> "CSE"
            else -> "TSX"
        }
    val exchangeLabel: String
        get() = if (market != "CA") "U.S." else when (venue) {
            "V" -> "TSXV"
            "NE" -> "Cboe Canada (NEO)"
            "CN" -> "CSE"
            else -> "TSX"
        }

    fun toJson(): JSONObject = JSONObject().put("b", base).put("m", market).put("x", venue)

    companion object {
        private val venueByExchange = mapOf(
            "TSX" to "TO", "XTSE" to "TO", "TSE" to "TO", "TO" to "TO", "TOR" to "TO",
            "TSXV" to "V", "XTSX" to "V", "V" to "V", "CVE" to "V",
            "NEO" to "NE", "NEOE" to "NE", "XNEO" to "NE", "CBOE CANADA" to "NE", "NE" to "NE", "CBOECA" to "NE",
            "CNSX" to "CN", "XCNQ" to "CN", "CSE" to "CN", "CN" to "CN",
        )

        fun fromJson(o: JSONObject): Ticker {
            val venue = o.optString("x").ifEmpty { if (o.optBoolean("v")) "V" else "TO" }
            return Ticker(o.getString("b"), o.getString("m"), venue)
        }

        /** Normalises a broker or user-typed symbol such as "XEQT.TO", "QDAY.NE", "RY", "AAPL", "SHOP:TSX". */
        fun parse(raw: String, exchange: String? = null, currency: String? = null): Ticker {
            var s = raw.trim().uppercase()
            var venue: String? = null
            val suffixes = listOf(
                ".TO" to "TO", ".TSX" to "TO", ":TSX" to "TO", ":CA" to "TO",
                ".V" to "V", ".VN" to "V", ".TSXV" to "V", ":TSXV" to "V",
                ".NE" to "NE", ".NEO" to "NE", ":NEO" to "NE",
                ".CN" to "CN", ".CSE" to "CN", ":CSE" to "CN",
            )
            for ((suf, v) in suffixes) {
                if (s.endsWith(suf) && s.length > suf.length) { s = s.removeSuffix(suf); venue = v; break }
            }
            if (s.endsWith(":US")) s = s.removeSuffix(":US")
            val ex = exchange?.trim()?.uppercase()
            // The exchange field is more specific than a .TO suffix, so it wins when present.
            val exVenue = ex?.let { venueByExchange[it] ?: if (it.contains("NEO") || it.contains("CBOE CA")) "NE" else null }
            if (exVenue != null) venue = exVenue
            if (venue == null && ex.isNullOrEmpty() && currency?.uppercase() == "CAD") venue = "TO"
            s = s.replace('-', '.')
            return if (venue != null) Ticker(s, "CA", venue) else Ticker(s, "US")
        }
    }
}

data class Quote(
    val price: Double,
    val prevClose: Double?,
    val high52: Double? = null,
    val low52: Double? = null,
    val currency: String? = null,
    val name: String? = null,
    val time: Long = System.currentTimeMillis(),
) {
    val change: Double? get() = prevClose?.let { price - it }
    val changePct: Double? get() = prevClose?.takeIf { it != 0.0 }?.let { (price - it) / it * 100 }
}

data class Account(val id: String, val name: String)

data class Position(
    val accountId: String,
    val ticker: Ticker,
    val name: String,
    val units: Double,
    val avgCost: Double?,
    val currency: String,
    val brokerPrice: Double?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("a", accountId).put("t", ticker.toJson()).put("n", name).put("u", units)
        .put("c", avgCost ?: JSONObject.NULL).put("cur", currency).put("p", brokerPrice ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = Position(
            o.getString("a"), Ticker.fromJson(o.getJSONObject("t")), o.optString("n"), o.getDouble("u"),
            if (o.isNull("c")) null else o.getDouble("c"), o.optString("cur", "CAD"),
            if (o.isNull("p")) null else o.getDouble("p"),
        )
    }
}

data class Dividend(val accountId: String, val tickerId: String?, val amount: Double, val currency: String, val date: String) {
    fun toJson(): JSONObject = JSONObject().put("a", accountId).put("t", tickerId ?: JSONObject.NULL)
        .put("amt", amount).put("cur", currency).put("d", date)

    companion object {
        fun fromJson(o: JSONObject) = Dividend(
            o.getString("a"), if (o.isNull("t")) null else o.getString("t"),
            o.getDouble("amt"), o.optString("cur", "CAD"), o.optString("d"),
        )
    }
}

data class WatchItem(val ticker: Ticker, val alert: Double? = null, val alertAbove: Boolean = true) {
    fun toJson(): JSONObject = JSONObject().put("t", ticker.toJson())
        .put("al", alert ?: JSONObject.NULL).put("up", alertAbove)

    companion object {
        fun fromJson(o: JSONObject) = WatchItem(
            Ticker.fromJson(o.getJSONObject("t")),
            if (o.isNull("al")) null else o.getDouble("al"), o.optBoolean("up", true),
        )
    }
}

/** A point on a price or value chart: epoch seconds and value. */
data class Pt(val t: Long, val v: Double)

enum class Range(val label: String) { D1("1D"), W1("1W"), M1("1M"), M3("3M"), Y1("1Y"), ALL("All") }

// ---- Lenient JSON helpers: broker responses vary, so look in several places. ----

/** Follows a dotted path like "symbol.symbol.symbol"; returns the raw value or null. */
fun JSONObject.at(path: String): Any? {
    var cur: Any? = this
    for (part in path.split('.')) {
        cur = (cur as? JSONObject)?.opt(part)
        if (cur == null || cur == JSONObject.NULL) return null
    }
    return cur
}

fun JSONObject.str(vararg paths: String): String? {
    for (p in paths) {
        val v = at(p)
        if (v is String && v.isNotBlank()) return v
    }
    return null
}

fun JSONObject.num(vararg paths: String): Double? {
    for (p in paths) {
        when (val v = at(p)) {
            is Number -> return v.toDouble()
            is String -> v.toDoubleOrNull()?.let { return it }
        }
    }
    return null
}

/** Accepts either a bare array or an object wrapping the list under a common key. */
fun listFrom(body: String, vararg keys: String): List<JSONObject> {
    val t = body.trim()
    val arr: JSONArray? = if (t.startsWith("[")) JSONArray(t) else {
        val o = JSONObject(t)
        keys.firstNotNullOfOrNull { o.optJSONArray(it) }
    }
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
}
