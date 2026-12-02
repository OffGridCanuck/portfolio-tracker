package com.brightwick.portfolio.data

import android.content.Context
import org.json.JSONArray

/**
 * Settings and cached data, kept in the app's private storage on the phone.
 * Backups are switched off in the manifest so keys never leave the device.
 */
class Store(context: Context) {
    private val p = context.getSharedPreferences("portfolio", Context.MODE_PRIVATE)

    var snapClientId: String
        get() = p.getString("snapClientId", "").orEmpty()
        set(v) = p.edit().putString("snapClientId", v.trim()).apply()
    var snapConsumerKey: String
        get() = p.getString("snapConsumerKey", "").orEmpty()
        set(v) = p.edit().putString("snapConsumerKey", v.trim()).apply()
    var snapUserId: String
        get() = p.getString("snapUserId", "").orEmpty()
        set(v) = p.edit().putString("snapUserId", v.trim()).apply()
    var snapUserSecret: String
        get() = p.getString("snapUserSecret", "").orEmpty()
        set(v) = p.edit().putString("snapUserSecret", v.trim()).apply()

    /** "yahoo" or "twelve". */
    var provider: String
        get() = p.getString("provider", "twelve") ?: "twelve"
        set(v) = p.edit().putString("provider", v).apply()
    var twelveKey: String
        get() = p.getString("twelveKey", "").orEmpty()
        set(v) = p.edit().putString("twelveKey", v.trim()).apply()

    var includeDividends: Boolean
        get() = p.getBoolean("incDiv", true)
        set(v) = p.edit().putBoolean("incDiv", v).apply()
    var lastFx: Double
        get() = p.getFloat("lastFx", 1.39f).toDouble()
        set(v) = p.edit().putFloat("lastFx", v.toFloat()).apply()
    var lastSync: Long
        get() = p.getLong("lastSync", 0)
        set(v) = p.edit().putLong("lastSync", v).apply()

    var accounts: List<Account>
        get() = arr("accounts").map { Account(it.getString("id"), it.getString("name")) }
        set(v) = putArr("accounts", v.map { org.json.JSONObject().put("id", it.id).put("name", it.name) })
    var positions: List<Position>
        get() = arr("positions").mapNotNull { runCatching { Position.fromJson(it) }.getOrNull() }
        set(v) = putArr("positions", v.map { it.toJson() })
    var dividends: List<Dividend>
        get() = arr("dividends").mapNotNull { runCatching { Dividend.fromJson(it) }.getOrNull() }
        set(v) = putArr("dividends", v.map { it.toJson() })
    var watchlist: List<WatchItem>
        get() = if (!p.contains("watchlist")) defaultWatchlist
            else arr("watchlist").mapNotNull { runCatching { WatchItem.fromJson(it) }.getOrNull() }
        set(v) = putArr("watchlist", v.map { it.toJson() })

    private fun arr(key: String): List<org.json.JSONObject> {
        val a = runCatching { JSONArray(p.getString(key, "[]")) }.getOrElse { JSONArray() }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun putArr(key: String, items: List<org.json.JSONObject>) {
        val a = JSONArray(); items.forEach { a.put(it) }
        p.edit().putString(key, a.toString()).apply()
    }

    /** Per-share distribution history per ticker id, used to split payments between held and sold shares. */
    var divInfo: Map<String, DivInfo>
        get() {
            val o = runCatching { org.json.JSONObject(p.getString("divInfo", "{}")) }.getOrElse { org.json.JSONObject() }
            return o.keys().asSequence().mapNotNull { k -> o.optJSONObject(k)?.let { k to DivInfo.fromJson(it) } }.toMap()
        }
        set(v) {
            val o = org.json.JSONObject(); v.forEach { (k, i) -> o.put(k, i.toJson()) }
            p.edit().putString("divInfo", o.toString()).apply()
        }

    /** Paper (simulated) accounts and their trades. */
    var paper: List<PaperAccount>
        get() = arr("paper").mapNotNull { runCatching { PaperAccount.fromJson(it) }.getOrNull() }
        set(v) = putArr("paper", v.map { it.toJson() })

    /** Which accounts the Compare page shows (keys like "ws:all", "ws:<id>", "paper:<id>"). */
    var compareSelection: Set<String>
        get() = p.getStringSet("compare", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("compare", HashSet(v)).apply()

    val hasSnapKeys: Boolean get() = snapClientId.isNotBlank() && snapConsumerKey.isNotBlank()

    fun provider(): QuoteProvider =
        if (provider == "yahoo" || twelveKey.isBlank()) YahooProvider() else TwelveDataProvider(twelveKey)

    companion object {
        val defaultWatchlist = listOf(
            WatchItem(Ticker("TD", "CA")), WatchItem(Ticker("BNS", "CA")), WatchItem(Ticker("AAPL", "US")),
        )
    }
}
