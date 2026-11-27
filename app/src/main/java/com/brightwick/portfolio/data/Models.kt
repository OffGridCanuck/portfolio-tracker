package com.brightwick.portfolio.data

import org.json.JSONArray
import org.json.JSONObject

/** A tradable symbol. market = "CA" (TSX / TSX-V) or "US". */
data class Ticker(val base: String, val market: String, val venture: Boolean = false) {
    val id: String get() = "$base:$market"
    val display: String get() = if (market == "CA") base else base
    val yahoo: String
        get() {
            val b = base.replace('.', '-')
            return when {
                market == "CA" && venture -> "$b.V"
                market == "CA" -> "$b.TO"
                else -> b
            }
        }
    val twelve: String get() = if (market == "CA") "$base:${if (venture) "TSXV" else "TSX"}" else base

    fun toJson(): JSONObject = JSONObject().put("b", base).put("m", market).put("v", venture)

    companion object {
        private val caExchanges = setOf(
            "TSX", "XTSE", "TSE", "TO", "TOR", "TSXV", "XTSX", "V", "CVE",
            "NEO", "NEOE", "CBOE CANADA", "CNSX", "XCNQ", "CSE"
        )
        private val ventureExchanges = setOf("TSXV", "XTSX", "V", "CVE")

        fun fromJson(o: JSONObject) = Ticker(o.getString("b"), o.getString("m"), o.optBoolean("v"))

        /** Normalises a broker or user-typed symbol such as "XEQT.TO", "RY", "AAPL", "SHOP:TSX". */
        fun parse(raw: String, exchange: String? = null, currency: String? = null): Ticker {
            var s = raw.trim().uppercase()
            var ca = false
            var venture = false
            val suffixes = listOf(".TO" to false, ".TSX" to false, ".V" to true, ".VN" to true,
                ".TSXV" to true, ".NE" to false, ".CN" to false, ":TSX" to false, ":TSXV" to true, ":CA" to false)
            for ((suf, v) in suffixes) {
                if (s.endsWith(suf) && s.length > suf.length) {
                    s = s.removeSuffix(suf); ca = true; venture = v; break
                }
            }
            if (s.endsWith(":US")) s = s.removeSuffix(":US")
            val ex = exchange?.trim()?.uppercase()
            if (!ca && ex != null && ex in caExchanges) { ca = true; venture = ex in ventureExchanges }
            if (!ca && ex.isNullOrEmpty() && currency?.uppercase() == "CAD") ca = true
            s = s.replace('-', '.')
            return Ticker(s, if (ca) "CA" else "US", venture)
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
