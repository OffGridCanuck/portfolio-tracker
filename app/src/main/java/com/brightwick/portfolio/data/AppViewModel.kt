package com.brightwick.portfolio.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One symbol's position summed across the selected accounts, valued in CAD. */
data class Holding(
    val ticker: Ticker,
    val name: String,
    val units: Double,
    val avgCost: Double?,
    val currency: String,
    val price: Double?,
    val changePct: Double?,
    val costCad: Double,
    val valueCad: Double,
    val dayChangeCad: Double,
    /** Every distribution received on this symbol, including on shares since sold. */
    val dividendsCad: Double,
    val dividends: List<Dividend>,
    val priceIsLive: Boolean,
    /** The part of [dividendsCad] earned by the shares you still hold. Used for returns. */
    val currentDividendsCad: Double = dividendsCad,
) {
    val priceGainCad: Double get() = valueCad - costCad
    /** Distributions paid on shares you have since sold (not counted in returns). */
    val soldDividendsCad: Double get() = (dividendsCad - currentDividendsCad).coerceAtLeast(0.0)
    fun totalGainCad(withDivs: Boolean) = priceGainCad + if (withDivs) currentDividendsCad else 0.0
}

val INDEX_PROXIES = listOf(
    Triple("S&P/TSX 60", Ticker("XIU", "CA"), "XIU · CAD"),
    Triple("S&P 500", Ticker("SPY", "US"), "SPY · USD"),
    Triple("Nasdaq", Ticker("QQQ", "US"), "QQQ · USD"),
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)

    private val _accounts = MutableStateFlow(store.accounts)
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()
    private val _positions = MutableStateFlow(store.positions)
    val positions: StateFlow<List<Position>> = _positions.asStateFlow()
    private val _dividends = MutableStateFlow(store.dividends)
    val dividends: StateFlow<List<Dividend>> = _dividends.asStateFlow()
    private val _watchlist = MutableStateFlow(store.watchlist)
    val watchlist: StateFlow<List<WatchItem>> = _watchlist.asStateFlow()

    /** Quotes keyed by the provider's own symbol string. */
    private val _quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())
    val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()
    private val _sparks = MutableStateFlow<Map<String, List<Pt>>>(emptyMap())
    val sparks: StateFlow<Map<String, List<Pt>>> = _sparks.asStateFlow()
    private val _history = MutableStateFlow<Map<Range, List<Pt>>>(emptyMap())
    val history: StateFlow<Map<Range, List<Pt>>> = _history.asStateFlow()

    /** For each range: each holding's first price in that range (native currency), keyed by ticker id. */
    private val _starts = MutableStateFlow<Map<Range, Map<String, Double>>>(emptyMap())
    val starts: StateFlow<Map<Range, Map<String, Double>>> = _starts.asStateFlow()

    private val divSource = YahooProvider()
    private val _divInfo = MutableStateFlow(store.divInfo)
    val divInfo: StateFlow<Map<String, DivInfo>> = _divInfo.asStateFlow()
    private var divLoading = false

    // ---------- Paper trading ----------

    private val _paper = MutableStateFlow(store.paper)
    val paper: StateFlow<List<PaperAccount>> = _paper.asStateFlow()

    private fun savePaper(l: List<PaperAccount>) { _paper.value = l; store.paper = l; providerVersion.update { it + 1 } }
    fun createPaper(name: String): String {
        val a = PaperAccount.new(name.trim().ifBlank { "Paper account ${_paper.value.size + 1}" })
        savePaper(_paper.value + a); return a.id
    }
    fun renamePaper(id: String, name: String) = savePaper(_paper.value.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })
    fun deletePaper(id: String) = savePaper(_paper.value.filter { it.id != id })
    fun deleteTrade(accountId: String, tradeId: String) =
        savePaper(_paper.value.map { if (it.id == accountId) it.copy(trades = it.trades.filter { t -> t.id != tradeId }) else it })

    /** Records a paper trade at the given live price. Returns an error message, or null on success. */
    fun paperTrade(accountId: String, t: Ticker, name: String, buy: Boolean, qty: Double, price: Double, currency: String): String? {
        if (qty <= 0 || price <= 0) return "Enter a quantity above zero."
        val acct = _paper.value.firstOrNull { it.id == accountId } ?: return "Account not found."
        if (!buy) {
            val held = paperPositions(acct.trades).firstOrNull { it.ticker.id == t.id }?.units ?: 0.0
            if (qty > held + 1e-9) return "You only hold ${held} shares of ${t.display} in this account."
        }
        val trade = PaperTrade(java.util.UUID.randomUUID().toString(), t, name, buy, qty, price, currency.uppercase(), System.currentTimeMillis())
        savePaper(_paper.value.map { if (it.id == accountId) it.copy(trades = it.trades + trade) else it })
        refreshDividendInfo()
        return null
    }

    private val names = mutableMapOf<String, String>()
    fun rememberName(h: SecurityHit) { names[h.ticker.id] = h.name }
    fun nameFor(t: Ticker): String? = names[t.id]
        ?: _paper.value.flatMap { it.trades }.firstOrNull { it.ticker.id == t.id && it.name.isNotBlank() }?.name
        ?: _positions.value.firstOrNull { it.ticker.id == t.id }?.name

    /** A fresh live quote for one security: the chosen quote source first, then Yahoo. */
    suspend fun liveQuote(t: Ticker): Quote? {
        val p = provider
        val q = runCatching { p.quotes(listOf(p.symbolFor(t)))[p.symbolFor(t)] }.getOrNull()
            ?: runCatching { divSource.quotes(listOf(t.yahoo))[t.yahoo] }.getOrNull()
        q?.let { got -> _quotes.update { it + (p.symbolFor(t) to got) } }
        return q
    }

    fun paperSummary(a: PaperAccount): Pair<AccountSummary, List<Pair<PaperPosition, Double>>> {
        val info = _divInfo.value
        var invested = 0.0; var value = 0.0; var divs = 0.0; var realized = 0.0
        val rows = paperPositions(a.trades).map { pp ->
            val px = quoteFor(pp.ticker)?.price ?: a.trades.lastOrNull { it.ticker.id == pp.ticker.id }?.price ?: 0.0
            val v = toCad(pp.units * px, pp.currency)
            invested += toCad(pp.costNative, pp.currency); value += v; realized += toCad(pp.realizedNative, pp.currency)
            // Distributions: each ex-date after the first buy pays on the shares held the day before it.
            info[pp.ticker.id]?.history?.forEach { e ->
                val held = pp.unitsTimeline.lastOrNull { it.first < e.exDate }?.second ?: 0.0
                if (held > 0 && !e.exDate.isAfter(java.time.LocalDate.now())) divs += toCad(held * e.amount, info[pp.ticker.id]?.currency ?: pp.currency)
            }
            pp to v
        }
        return AccountSummary("paper:${a.id}", a.name, "Paper", invested, value, divs, realized) to rows
    }

    /** Summary for one Wealthsimple account, or all of them when [accountId] is null. */
    fun realSummary(accountId: String?): AccountSummary {
        val hs = holdings(_positions.value, _dividends.value, accountId, _divInfo.value)
        val name = if (accountId == null) "All Wealthsimple" else _accounts.value.firstOrNull { it.id == accountId }?.name ?: "Account"
        return AccountSummary(accountId?.let { "ws:$it" } ?: "ws:all", name, "Wealthsimple",
            hs.sumOf { it.costCad }, hs.sumOf { it.valueCad }, hs.sumOf { it.currentDividendsCad })
    }

    val selectedAccount = MutableStateFlow<String?>(null)
    val includeDividends = MutableStateFlow(store.includeDividends)
    val syncing = MutableStateFlow(false)
    val lastSync = MutableStateFlow(store.lastSync)
    val lastQuoteAt = MutableStateFlow(0L)
    val message = MutableStateFlow<String?>(null)
    val quoteError = MutableStateFlow<String?>(null)
    val debug = MutableStateFlow<Map<String, String>>(emptyMap())

    private val providerVersion = MutableStateFlow(0)
    var provider: QuoteProvider = store.provider()
        private set
    private val historyAt = mutableMapOf<Range, Long>()

    init {
        if (store.hasSnapKeys && System.currentTimeMillis() - store.lastSync > 5 * 60_000) syncBroker()
        else refreshDividendInfo()
    }

    /** Fetches per-share distribution history for every holding (cached for 12 hours). */
    fun refreshDividendInfo() {
        if (divLoading) return
        divLoading = true
        viewModelScope.launch {
            try {
                val cur = _divInfo.value.toMutableMap()
                val paperTickers = _paper.value.flatMap { it.trades }.map { it.ticker }
                for (t in (_positions.value.map { it.ticker } + paperTickers).distinctBy { it.id }) {
                    val old = cur[t.id]
                    if (old != null && System.currentTimeMillis() - old.fetchedAt < 12 * 3600_000L) continue
                    runCatching { divSource.dividendInfo(t.yahoo) }.getOrNull()?.let { cur[t.id] = it; _divInfo.value = cur.toMap() }
                }
                store.divInfo = cur
            } finally {
                divLoading = false
            }
        }
    }

    fun fx(): Double = _quotes.value[provider.fxSymbol]?.price?.also { store.lastFx = it } ?: store.lastFx
    fun toCad(amount: Double, currency: String) = if (currency.equals("USD", true)) amount * fx() else amount
    fun quoteFor(t: Ticker): Quote? = _quotes.value[provider.symbolFor(t)]

    // ---------- Settings ----------

    fun saveSettings(clientId: String, consumerKey: String, userId: String, userSecret: String, prov: String, twelveKey: String) {
        val keysChanged = clientId != store.snapClientId || consumerKey != store.snapConsumerKey
        store.snapClientId = clientId; store.snapConsumerKey = consumerKey
        store.snapUserId = userId; store.snapUserSecret = userSecret
        store.provider = prov; store.twelveKey = twelveKey
        provider = store.provider()
        _quotes.value = emptyMap(); _sparks.value = emptyMap(); _history.value = emptyMap(); historyAt.clear()
        providerVersion.update { it + 1 }
        if (keysChanged && store.hasSnapKeys) syncBroker()
    }

    fun setIncludeDividends(v: Boolean) { includeDividends.value = v; store.includeDividends = v }
    fun selectAccount(id: String?) { selectedAccount.value = id; _history.value = emptyMap(); historyAt.clear() }

    // ---------- Wealthsimple via SnapTrade ----------

    fun syncBroker() {
        if (syncing.value) return
        if (!store.hasSnapKeys) { message.value = "Add your SnapTrade keys in Settings to load your holdings."; return }
        viewModelScope.launch {
            syncing.value = true
            try {
                val log = mutableMapOf<String, String>()
                val api = SnapTrade(store.snapClientId, store.snapConsumerKey, store.snapUserId, store.snapUserSecret) { k, v ->
                    log[k] = v.take(6000)
                }
                val accts = api.accounts()
                val pos = mutableListOf<Position>()
                val divs = mutableListOf<Dividend>()
                val problems = mutableListOf<String>()
                for (a in accts) {
                    runCatching { pos += api.positions(a.id) }.onFailure { problems += "${a.name} holdings: ${it.message}" }
                    runCatching { divs += api.dividends(a.id) }.onFailure { problems += "${a.name} dividends: ${it.message}" }
                }
                debug.value = log
                _accounts.value = accts; store.accounts = accts
                _positions.value = pos; store.positions = pos
                _dividends.value = divs; store.dividends = divs
                store.lastSync = System.currentTimeMillis(); lastSync.value = store.lastSync
                refreshDividendInfo()
                _history.value = emptyMap(); historyAt.clear()
                providerVersion.update { it + 1 }
                message.value = when {
                    accts.isEmpty() -> "Connected to SnapTrade, but no investment accounts were returned. Check that Wealthsimple is connected in your SnapTrade dashboard."
                    problems.isNotEmpty() -> problems.joinToString("\n").take(500)
                    else -> null
                }
            } catch (e: Http.HttpError) {
                debug.update { it + ("last error" to e.body.take(3000)) }
                message.value = when (e.code) {
                    401, 403 -> "SnapTrade rejected the keys (${e.code}). Re-check the client ID and consumer key in Settings."
                    429 -> "SnapTrade rate limit hit. Try again in a minute."
                    else -> "SnapTrade error ${e.code}: ${e.body.take(200)}"
                }
            } catch (e: Exception) {
                message.value = "Couldn't reach SnapTrade: ${e.message}"
            } finally {
                syncing.value = false
            }
        }
    }

    // ---------- Holdings maths ----------

    fun holdings(
        pos: List<Position> = _positions.value,
        divs: List<Dividend> = _dividends.value,
        account: String? = selectedAccount.value,
        info: Map<String, DivInfo> = _divInfo.value,
    ): List<Holding> {
        val p = pos.filter { account == null || it.accountId == account }
        val d = divs.filter { account == null || it.accountId == account }
        val divsBy = d.groupBy { it.tickerId }
        return p.groupBy { it.ticker.id }.map { (_, group) ->
            val first = group.first()
            val units = group.sumOf { it.units }
            val costNative = group.sumOf { it.units * (it.avgCost ?: 0.0) }
            val q = quoteFor(first.ticker)
            val price = q?.price ?: first.brokerPrice
            val cur = first.currency
            val value = price?.let { it * units } ?: costNative
            val pct = q?.changePct
            val dayNative = q?.change?.let { it * units } ?: 0.0
            val myDivs = divsBy[first.ticker.id].orEmpty().sortedByDescending { it.date }
            val unitsByAccount = group.groupBy { it.accountId }.mapValues { (_, l) -> l.sumOf { it.units } }
            Holding(
                ticker = first.ticker, name = first.name, units = units,
                avgCost = if (units != 0.0 && group.any { it.avgCost != null }) costNative / units else null,
                currency = cur, price = price, changePct = pct,
                costCad = toCad(costNative, cur), valueCad = toCad(value, cur), dayChangeCad = toCad(dayNative, cur),
                dividendsCad = myDivs.sumOf { toCad(it.amount, it.currency) }, dividends = myDivs, priceIsLive = q != null,
                currentDividendsCad = currentShareDividends(myDivs, unitsByAccount, info[first.ticker.id]),
            )
        }.sortedByDescending { it.valueCad }
    }

    /**
     * Splits each payment between shares still held and shares since sold.
     * Shares held on a payment = amount paid / per-share rate on its ex-date (from the fund's history).
     */
    private fun currentShareDividends(divs: List<Dividend>, unitsByAccount: Map<String, Double>, info: DivInfo?): Double {
        val ex = info?.sorted.orEmpty()
        val infoCur = info?.currency?.uppercase()
        return divs.sumOf { d ->
            val cad = toCad(d.amount, d.currency)
            val held = unitsByAccount[d.accountId] ?: 0.0
            val pay = runCatching { java.time.LocalDate.parse(d.date) }.getOrNull()
            val e = if (pay == null) null else ex.lastOrNull {
                it.exDate <= pay && java.time.temporal.ChronoUnit.DAYS.between(it.exDate, pay) <= 45
            }
            if (e == null || e.amount <= 0) {
                if (held > 0) cad else 0.0
            } else {
                val paidInFundCurrency = if (infoCur == "USD") cad / fx() else cad
                val sharesThen = paidInFundCurrency / e.amount
                if (sharesThen <= 0) cad else cad * (held / sharesThen).coerceIn(0.0, 1.0)
            }
        }
    }

    /** Dividends whose symbol no longer matches a current holding (e.g. sold positions). */
    fun otherDividendsCad(account: String? = selectedAccount.value): Double {
        val held = _positions.value.filter { account == null || it.accountId == account }.map { it.ticker.id }.toSet()
        return _dividends.value.filter { (account == null || it.accountId == account) && it.tickerId !in held }
            .sumOf { toCad(it.amount, it.currency) }
    }

    // ---------- Watchlist ----------

    fun addWatch(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (!Regex("^[A-Za-z0-9.\\-:^=/]{1,15}$").matches(s)) return "That doesn't look like a symbol."
        val t = Ticker.parse(s)
        if (_watchlist.value.any { it.ticker.id == t.id }) return "${t.display} is already on your watchlist."
        _watchlist.update { it + WatchItem(t) }; store.watchlist = _watchlist.value
        providerVersion.update { it + 1 }
        return null
    }

    fun removeWatch(t: Ticker) { _watchlist.update { l -> l.filter { it.ticker.id != t.id } }; store.watchlist = _watchlist.value }

    fun setAlert(t: Ticker, price: Double?) {
        val cur = quoteFor(t)?.price
        _watchlist.update { l ->
            val exists = l.any { it.ticker.id == t.id }
            val base = if (exists) l else l + WatchItem(t)
            base.map { if (it.ticker.id == t.id) it.copy(alert = price, alertAbove = cur == null || price == null || price >= cur) else it }
        }
        store.watchlist = _watchlist.value
        AlertWorker.schedule(getApplication())
    }

    // ---------- Live quotes ----------

    private fun wantedSymbols(): List<String> {
        val p = provider
        val out = linkedSetOf(p.fxSymbol)
        INDEX_PROXIES.forEach { out += p.symbolFor(it.second) }
        _positions.value.forEach { out += p.symbolFor(it.ticker) }
        _watchlist.value.forEach { out += p.symbolFor(it.ticker) }
        _paper.value.flatMap { it.trades }.map { it.ticker }.distinctBy { it.id }.forEach { out += p.symbolFor(it) }
        p.macro.forEach { out += it.symbol }
        return out.toList()
    }

    /** Runs while the app is on screen; restarts when settings or the symbol list change. */
    suspend fun runQuotes() {
        providerVersion.collectLatest {
            val p = provider
            var lastSpark = 0L
            while (true) {
                val syms = wantedSymbols()
                val chunks = if (p.perMinute == Int.MAX_VALUE) listOf(syms) else syms.chunked(p.perMinute)
                for ((i, chunk) in chunks.withIndex()) {
                    try {
                        val q = p.quotes(chunk)
                        _quotes.update { it + q }
                        lastQuoteAt.value = System.currentTimeMillis()
                        quoteError.value = if (q.isEmpty() && chunk.isNotEmpty()) "No prices returned by ${p.name}." else null
                    } catch (e: Exception) {
                        quoteError.value = "${p.name}: ${e.message?.take(160)}"
                    }
                    if (i < chunks.lastIndex) delay(61_000)
                }
                val sparkEvery = if (p.perMinute == Int.MAX_VALUE) 5 * 60_000L else 30 * 60_000L
                if (System.currentTimeMillis() - lastSpark > sparkEvery) {
                    lastSpark = System.currentTimeMillis()
                    for ((_, t, _) in INDEX_PROXIES) {
                        val s = p.symbolFor(t)
                        runCatching { p.history(s, Range.D1) }.getOrNull()?.let { h -> _sparks.update { it + (s to h) } }
                    }
                    if (p.perMinute != Int.MAX_VALUE) delay(61_000)
                }
                delay(if (p.perMinute == Int.MAX_VALUE) 15_000 else 61_000)
            }
        }
    }

    /** Portfolio value over time, using today's share counts. */
    fun loadHistory(range: Range) {
        val fresh = historyAt[range]?.let { System.currentTimeMillis() - it < 10 * 60_000 } == true
        if (fresh && _history.value[range] != null) return
        historyAt[range] = System.currentTimeMillis()
        viewModelScope.launch {
            val p = provider
            val held = holdings()
            if (held.isEmpty()) return@launch
            val series = mutableListOf<Pair<Holding, List<Pt>>>()
            for ((i, h) in held.withIndex()) {
                if (p.perMinute != Int.MAX_VALUE && i > 0 && i % p.perMinute == 0) delay(61_000)
                runCatching { p.history(p.symbolFor(h.ticker), range) }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }?.let { series += h to it }
            }
            if (series.isEmpty()) return@launch
            _starts.update { it + (range to series.associate { (h, sr) -> h.ticker.id to sr.first().v }) }
            val timeline = series.maxBy { it.second.size }.second.map { it.t }
            val fxNow = fx()
            val idx = IntArray(series.size)
            val pts = timeline.map { t ->
                var total = 0.0
                series.forEachIndexed { k, (h, s) ->
                    while (idx[k] + 1 < s.size && s[idx[k] + 1].t <= t) idx[k]++
                    val px = s[idx[k]].v
                    total += px * h.units * if (h.currency.equals("USD", true)) fxNow else 1.0
                }
                Pt(t, total)
            }
            _history.update { it + (range to pts) }
        }
    }
}
