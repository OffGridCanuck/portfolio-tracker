package com.brightwick.portfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brightwick.portfolio.data.AppViewModel
import com.brightwick.portfolio.data.Holding
import com.brightwick.portfolio.data.INDEX_PROXIES
import com.brightwick.portfolio.data.Range
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("h:mm a")
fun timeOf(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(clock)

fun syncedLabel(ms: Long): String {
    if (ms == 0L) return "not synced yet"
    val then = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    return if (then.toLocalDate() == today) "synced ${then.format(clock)}"
    else "synced ${then.format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))}"
}

@Composable
fun PortfolioScreen(vm: AppViewModel, onOpen: (Holding) -> Unit, onSettings: () -> Unit) {
    val quotes by vm.quotes.collectAsState()
    val positions by vm.positions.collectAsState()
    val divs by vm.dividends.collectAsState()
    val info by vm.divInfo.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val acct by vm.selectedAccount.collectAsState()
    val incDiv by vm.includeDividends.collectAsState()
    val syncing by vm.syncing.collectAsState()
    val lastSync by vm.lastSync.collectAsState()
    val msg by vm.message.collectAsState()
    val qErr by vm.quoteError.collectAsState()
    val lastQuote by vm.lastQuoteAt.collectAsState()
    val sparks by vm.sparks.collectAsState()
    val history by vm.history.collectAsState()
    val starts by vm.starts.collectAsState()
    var range by rememberSaveable { mutableStateOf(Range.D1) }
    var sortByMove by rememberSaveable { mutableStateOf(false) }

    val baseHoldings = remember(quotes, positions, divs, acct, info) { vm.holdings(positions, divs, acct, info) }
    // Each holding's price move over the selected period, in CAD and percent.
    val moves: Map<String, Move> = remember(baseHoldings, starts, range) {
        baseHoldings.associate { h ->
            h.ticker.id to if (range == Range.D1) Move(h.dayChangeCad, h.changePct)
            else {
                val start = starts[range]?.get(h.ticker.id)
                val px = h.price
                if (start == null || px == null || start == 0.0) Move(null, null)
                else Move(vm.toCad((px - start) * h.units, h.currency), (px / start - 1) * 100)
            }
        }
    }
    val holdings = if (sortByMove) baseHoldings.sortedByDescending { moves[it.ticker.id]?.pct ?: -1e9 } else baseHoldings
    val otherDivs = remember(quotes, positions, divs, acct) { vm.otherDividendsCad(acct) }
    LaunchedEffect(range, positions, acct) { if (positions.isNotEmpty()) vm.loadHistory(range) }

    val cost = holdings.sumOf { it.costCad }
    val value = holdings.sumOf { it.valueCad }
    val periodKnown = moves.values.any { it.cad != null }
    val day = moves.values.sumOf { it.cad ?: 0.0 }
    val periodLabel = when (range) {
        Range.D1 -> "today"
        Range.W1 -> "past week"
        Range.M1 -> "past month"
        Range.M3 -> "past 3 months"
        Range.Y1 -> "past year"
        Range.ALL -> "all time (price)"
    }
    val divTotal = holdings.sumOf { it.dividendsCad } + otherDivs
    val priceGain = value - cost
    // Returns count only distributions earned by shares still held, so they match the cost basis.
    val heldDivs = holdings.sumOf { it.currentDividendsCad }
    val total = priceGain + if (incDiv) heldDivs else 0.0

    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Portfolio", 22.sp, weight = FontWeight.Bold)
                    T("Wealthsimple · ${syncedLabel(lastSync)}", 12.sp, C.muted)
                }
                IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = C.muted)
                }
                IconButton(onClick = { vm.syncBroker() }, modifier = Modifier.size(48.dp)) {
                    if (syncing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = C.accent)
                    else Icon(Icons.Filled.Sync, contentDescription = "Sync with Wealthsimple", tint = C.text)
                }
            }
        }
        msg?.let { item { Banner(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) } }

        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                INDEX_PROXIES.forEach { (name, t, proxy) ->
                    val sym = vm.provider.symbolFor(t)
                    val q = quotes[sym]
                    Card(Modifier.weight(1f), pad = 10.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            T(name, 11.sp, C.textSoft, FontWeight.SemiBold, maxLines = 1)
                            T(proxy, 10.sp, C.muted, maxLines = 1)
                            T(price(q?.price), 15.sp, weight = FontWeight.SemiBold, num = true, modifier = Modifier.padding(top = 2.dp))
                            T(pct(q?.changePct), 12.sp, C.gain(q?.changePct), FontWeight.SemiBold, num = true)
                            LineChart(sparks[sym].orEmpty(), Modifier.fillMaxWidth().height(22.dp), C.gain(q?.changePct), 1.5.dp)
                        }
                    }
                }
            }
        }
        item {
            val txt = qErr ?: if (lastQuote == 0L) "Loading quotes…" else "Quotes via ${vm.provider.name} · updated ${timeOf(lastQuote)}"
            T(txt, 11.sp, if (qErr != null) C.warn else C.muted, modifier = Modifier.padding(horizontal = 20.dp))
        }

        if (positions.isEmpty()) {
            item {
                Card(Modifier.padding(20.dp)) {
                    T("No holdings yet", 16.sp, weight = FontWeight.SemiBold)
                    T(if (vm.store.hasSnapKeys) "Tap sync to pull your Wealthsimple holdings."
                        else "Add your SnapTrade client ID and consumer key in Settings to pull your Wealthsimple holdings.", 13.sp, C.muted)
                    Button(onClick = if (vm.store.hasSnapKeys) ({ vm.syncBroker() }) else onSettings) {
                        Text(if (vm.store.hasSnapKeys) "Sync now" else "Open Settings")
                    }
                }
            }
            return@LazyColumn
        }

        if (accounts.size > 1) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val chip = FilterChipDefaults.filterChipColors(selectedContainerColor = C.accentBg, selectedLabelColor = C.accentText, labelColor = C.muted)
                    FilterChip(acct == null, { vm.selectAccount(null) }, { Text("All accounts") }, colors = chip)
                    accounts.forEach { a -> FilterChip(acct == a.id, { vm.selectAccount(a.id) }, { Text(a.name) }, colors = chip) }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T("Total value (CAD)", 13.sp, C.muted)
                T(money(value), 36.sp, weight = FontWeight.Bold, num = true)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (periodKnown) T("${money(day, true)} (${pct(if (value - day != 0.0) day / (value - day) * 100 else null)}) $periodLabel", 14.sp, C.gain(day), FontWeight.SemiBold, num = true)
                    else T("Loading $periodLabel…", 14.sp, C.muted)
                }
                T("${money(total, true)} (${pct(if (cost > 0) total / cost * 100 else null)}) all-time${if (incDiv) " incl. divs" else ""}",
                    14.sp, C.gain(total), FontWeight.SemiBold, num = true)
            }
        }

        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                val pts = history[range].orEmpty()
                val up = pts.size < 2 || pts.last().v >= pts.first().v
                Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                    if (pts.size < 2) T("Loading chart…", 12.sp, C.muted)
                    else LineChart(pts, Modifier.fillMaxWidth().height(150.dp), if (up) C.up else C.down, 2.2.dp)
                }
                if (pts.size >= 2) {
                    val ch = pts.last().v - pts.first().v
                    T("${money(ch, true)} (${pct(ch / pts.first().v * 100)}) over ${range.label} · price only, today's share counts",
                        11.sp, C.muted, modifier = Modifier.padding(top = 4.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Range.entries.forEach { r -> Pill(r == range, r.label, { range = r }) }
                }
            }
        }

        item {
            Card(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T("Total return", 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    T("Include dividends", 12.sp, C.textSoft, modifier = Modifier.padding(end = 8.dp))
                    Switch(incDiv, { vm.setIncludeDividends(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = C.accentBg, checkedThumbColor = C.accentText))
                }
                Row(Modifier.fillMaxWidth()) {
                    Stat("Cost basis", money(cost), modifier = Modifier.weight(1f))
                    Stat("Price gain", money(priceGain, true), C.gain(priceGain), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    Stat("Dividends received", money(divTotal, true), C.accent, Modifier.weight(1f))
                    Stat(if (incDiv) "Total (incl. divs)" else "Total (price only)",
                        "${money(total, true)} (${pct(if (cost > 0) total / cost * 100 else null)})", C.gain(total), Modifier.weight(1f))
                }
                if (divTotal - heldDivs > 0.5) T("Total return counts ${money(heldDivs)} paid on shares you still hold. The other ${money(divTotal - heldDivs)} was paid on shares you've sold.", 11.sp, C.muted)
            }
        }

        item {
            SectionTitle("Holdings", Modifier.padding(horizontal = 20.dp).padding(top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Sort", 12.sp, C.muted, modifier = Modifier.padding(end = 2.dp))
                    Pill(!sortByMove, "Value", { sortByMove = false })
                    Pill(sortByMove, "Move ${range.label}", { sortByMove = true })
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 4.dp)) {
                T("Shares · price · ${range.label} move", 11.sp, C.muted, modifier = Modifier.weight(1f))
                T(if (incDiv) "Value · all-time incl. divs" else "Value · all-time price", 11.sp, C.muted)
            }
        }
        items(holdings, key = { it.ticker.id }) { h ->
            Column(Modifier.padding(horizontal = 20.dp)) {
                HorizontalDivider(color = C.line)
                HoldingRow(h, incDiv, moves[h.ticker.id] ?: Move(null, null), range.label) { onOpen(h) }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun HoldingRow(h: Holding, incDiv: Boolean, move: Move, rangeLabel: String, onClick: () -> Unit) {
    val g = h.totalGainCad(incDiv)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            T(h.ticker.display, 15.sp, weight = FontWeight.Bold)
            T("  ${qty(h.units)} sh" + if (h.ticker.market == "US") " · USD" else "", 12.sp, C.muted, num = true, maxLines = 1, modifier = Modifier.weight(1f))
            T(money(h.valueCad), 15.sp, weight = FontWeight.SemiBold, num = true)
        }
        Row(Modifier.fillMaxWidth()) {
            T("avg ${h.avgCost?.let { price(it) } ?: "—"} · now ${price(h.price)}", 12.sp, C.muted, num = true, maxLines = 1, modifier = Modifier.weight(1f))
            T("${money(g, true)} (${pct(if (h.costCad > 0) g / h.costCad * 100 else null)})", 12.sp, C.gain(g), FontWeight.SemiBold, num = true)
        }
        Row(Modifier.fillMaxWidth()) {
            T(if (move.cad == null) "$rangeLabel: loading…" else "$rangeLabel: ${money(move.cad, true)} (${pct(move.pct)})",
                12.sp, C.gain(move.pct), FontWeight.SemiBold, num = true, maxLines = 1, modifier = Modifier.weight(1f))
            T(if (h.dividendsCad > 0) "Div ${money(h.dividendsCad)}" else "No dividends", 12.sp, C.accent, num = true)
        }
    }
}

data class Move(val cad: Double?, val pct: Double?)
