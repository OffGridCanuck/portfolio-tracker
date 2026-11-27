package com.brightwick.portfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brightwick.portfolio.data.AppViewModel
import com.brightwick.portfolio.data.INDEX_PROXIES
import com.brightwick.portfolio.data.Ticker
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

fun marketStatus(): String {
    val now = ZonedDateTime.now(ZoneId.of("America/Toronto"))
    val weekend = now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY
    val t = now.toLocalTime()
    return when {
        weekend -> "Markets closed for the weekend"
        t.isBefore(LocalTime.of(9, 30)) -> "Pre-market · TSX and NYSE open 9:30 AM ET"
        t.isBefore(LocalTime.of(16, 0)) -> "TSX open · NYSE open · closes 4:00 PM ET"
        else -> "Markets closed · reopen 9:30 AM ET"
    } + " (holidays not shown)"
}

@Composable
fun MarketsScreen(vm: AppViewModel, onOpen: (Ticker) -> Unit) {
    val quotes by vm.quotes.collectAsState()
    val sparks by vm.sparks.collectAsState()
    val positions by vm.positions.collectAsState()
    val watch by vm.watchlist.collectAsState()
    var gainers by rememberSaveable { mutableStateOf(true) }
    val p = vm.provider

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)) {
            T("Markets", 22.sp, weight = FontWeight.Bold)
            T(marketStatus(), 12.sp, C.muted)
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            SectionTitle("Indices")
            INDEX_PROXIES.forEach { (name, t, proxy) ->
                val sym = p.symbolFor(t)
                val q = quotes[sym]
                HorizontalDivider(color = C.line)
                Row(Modifier.fillMaxWidth().clickable { onOpen(t) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(120.dp)) {
                        T(name, 14.sp, weight = FontWeight.SemiBold)
                        T(proxy, 12.sp, C.muted)
                    }
                    LineChart(sparks[sym].orEmpty(), Modifier.width(90.dp).height(30.dp), C.gain(q?.changePct), 1.5.dp)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        T(price(q?.price), 14.sp, weight = FontWeight.SemiBold, num = true)
                        T(pct(q?.changePct), 12.sp, C.gain(q?.changePct), FontWeight.SemiBold, num = true)
                    }
                }
            }
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            SectionTitle("Currencies, commodities & rates")
            p.macro.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { m ->
                        val q = quotes[m.symbol]
                        Card(Modifier.weight(1f), pad = 12.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                T(m.label, 12.sp, C.muted)
                                T(price(q?.price, m.decimals) + if (q != null) m.suffix else "", 16.sp, weight = FontWeight.SemiBold, num = true)
                                T(pct(q?.changePct), 12.sp, C.gain(q?.changePct), FontWeight.SemiBold, num = true)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            SectionTitle("Movers in your portfolio & watchlist")
            Row(Modifier.fillMaxWidth().background(C.surface, RoundedCornerShape(12.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Pill(gainers, "Gainers", { gainers = true }, Modifier.weight(1f))
                Pill(!gainers, "Losers", { gainers = false }, Modifier.weight(1f))
            }
            val tickers = (positions.map { it.ticker to it.name } + watch.map { it.ticker to (quotes[p.symbolFor(it.ticker)]?.name ?: "") })
                .distinctBy { it.first.id }
            val ranked = tickers.mapNotNull { (t, n) -> quotes[p.symbolFor(t)]?.changePct?.let { Triple(t, n, it) } }
                .filter { if (gainers) it.third >= 0 else it.third < 0 }
                .sortedBy { if (gainers) -it.third else it.third }.take(8)
            Spacer(Modifier.height(6.dp))
            if (ranked.isEmpty()) T(if (gainers) "Nothing up today yet." else "Nothing down today.", 13.sp, C.muted, modifier = Modifier.padding(vertical = 12.dp))
            ranked.forEach { (t, n, c) ->
                val q = quotes[p.symbolFor(t)]
                HorizontalDivider(color = C.line)
                Row(Modifier.fillMaxWidth().clickable { onOpen(t) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(t.display, 14.sp, weight = FontWeight.Bold)
                        if (n.isNotBlank()) T(n, 12.sp, C.muted, maxLines = 1)
                    }
                    T(price(q?.price), 14.sp, weight = FontWeight.SemiBold, num = true, modifier = Modifier.padding(end = 10.dp))
                    Box(Modifier.widthIn(min = 72.dp).background(if (c >= 0) Color(0xFF14301F) else Color(0xFF3A1A1A), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp)) {
                        T(pct(c), 13.sp, C.gain(c), FontWeight.Bold, num = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            T("Market-wide TSX movers need a paid data plan, so this ranks the symbols you own and watch.", 11.sp, C.muted, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

