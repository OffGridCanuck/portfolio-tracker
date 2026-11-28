package com.brightwick.portfolio.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** One per-share distribution, dated by its ex-dividend date. */
data class DivEvent(val exDate: LocalDate, val amount: Double)

/** A change in the per-share rate between two consecutive distributions. */
data class RateChange(val date: LocalDate, val from: Double, val to: Double) {
    val pct: Double get() = if (from == 0.0) 0.0 else (to - from) / from * 100
    val isCut: Boolean get() = to < from
}

/**
 * What we know about a fund's distributions, worked out from its payment history.
 * Future dates are ESTIMATES that follow the past schedule until the fund announces.
 */
data class DivInfo(
    val history: List<DivEvent>,
    val currency: String?,
    val fetchedAt: Long = System.currentTimeMillis(),
) {
    val sorted: List<DivEvent> get() = history.sortedBy { it.exDate }
    val last: DivEvent? get() = sorted.lastOrNull()
    val rate: Double get() = last?.amount ?: 0.0

    /** Payments per year: 12, 4, 2 or 1, from the typical gap between recent ex-dates. */
    val perYear: Int
        get() {
            val s = sorted.takeLast(7)
            if (s.size < 2) return if (s.isEmpty()) 0 else 12
            val gaps = s.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.exDate, b.exDate) }.sorted()
            val med = gaps[gaps.size / 2]
            return when {
                med <= 45 -> 12
                med <= 120 -> 4
                med <= 240 -> 2
                else -> 1
            }
        }

    val annualPerShare: Double get() = rate * perYear

    /** Is the fund still paying? No distribution for 2.5 normal gaps means suspended. */
    val active: Boolean
        get() {
            val l = last ?: return false
            if (perYear == 0) return false
            val gapDays = 365L / perYear
            return ChronoUnit.DAYS.between(l.exDate, LocalDate.now()) < gapDays * 5 / 2
        }

    /** Most recent change in the per-share rate, ignoring tiny wobbles under 0.5%. */
    val lastChange: RateChange?
        get() {
            val s = sorted
            for (i in s.lastIndex downTo 1) {
                val a = s[i - 1].amount; val b = s[i].amount
                if (a > 0 && abs(b - a) / a > 0.005) return RateChange(s[i].exDate, a, b)
            }
            return null
        }

    /** Rate change vs. about a year ago, in percent. */
    val change12m: Double?
        get() {
            val l = last ?: return null
            val yearAgo = sorted.lastOrNull { it.exDate <= l.exDate.minusDays(330) } ?: return null
            return if (yearAgo.amount == 0.0) null else (l.amount - yearAgo.amount) / yearAgo.amount * 100
        }

    /** Estimated future ex-dates up to [until], stepping from the last known one. */
    fun projectedExDates(until: LocalDate): List<LocalDate> {
        val l = last ?: return emptyList()
        if (perYear == 0 || !active) return emptyList()
        val step = 12 / perYear
        val out = mutableListOf<LocalDate>()
        var k = 1
        while (true) {
            val d = l.exDate.plusMonths((step * k).toLong())
            if (d > until) break
            out += d
            k++
        }
        return out
    }

    fun toJson(): JSONObject {
        val a = JSONArray()
        history.forEach { a.put(JSONObject().put("d", it.exDate.toString()).put("a", it.amount)) }
        return JSONObject().put("h", a).put("c", currency ?: JSONObject.NULL).put("t", fetchedAt)
    }

    companion object {
        fun fromJson(o: JSONObject): DivInfo {
            val a = o.optJSONArray("h") ?: JSONArray()
            val h = (0 until a.length()).mapNotNull { i ->
                val e = a.optJSONObject(i) ?: return@mapNotNull null
                runCatching { DivEvent(LocalDate.parse(e.getString("d")), e.getDouble("a")) }.getOrNull()
            }
            return DivInfo(h, if (o.isNull("c")) null else o.optString("c"), o.optLong("t"))
        }

        /** Parses the "events.dividends" block of a Yahoo chart response. */
        fun fromYahoo(result: JSONObject): DivInfo {
            val divs = result.optJSONObject("events")?.optJSONObject("dividends")
            val out = mutableListOf<DivEvent>()
            divs?.keys()?.forEach { k ->
                val e = divs.optJSONObject(k) ?: return@forEach
                val ts = e.optLong("date", k.toLongOrNull() ?: return@forEach)
                val amt = e.optDouble("amount", Double.NaN)
                if (!amt.isNaN() && amt > 0) out += DivEvent(Instant.ofEpochSecond(ts).atZone(ZoneOffset.UTC).toLocalDate(), amt)
            }
            val cur = result.optJSONObject("meta")?.optString("currency")?.takeIf { it.isNotBlank() }
            return DivInfo(out.distinctBy { it.exDate }.sortedBy { it.exDate }, cur)
        }
    }
}

/** An expected (future) or received (past) payment, placed on the calendar. */
data class CalEvent(
    val ticker: Ticker,
    val date: LocalDate,
    val kind: Kind,
    val amountCad: Double,
    val perShare: Double?,
    val units: Double?,
    val estimated: Boolean,
) {
    enum class Kind { PAY, EX }
}

/** How a holding has done once distributions are counted. */
enum class Health(val label: String) { GROWING("Growing"), COVERED("Covered"), ERODING("Eroding") }
