package com.brightwick.portfolio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brightwick.portfolio.data.AppViewModel
import com.brightwick.portfolio.data.Pt
import com.brightwick.portfolio.data.Range
import com.brightwick.portfolio.data.Ticker
import java.time.LocalDate

@Composable
fun HoldingScreen(vm: AppViewModel, ticker: Ticker, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val quotes by vm.quotes.collectAsState()
    val positions by vm.positions.collectAsState()
    val divs by vm.dividends.collectAsState()
    val info by vm.divInfo.collectAsState()
    val acct by vm.selectedAccount.collectAsState()
    val watch by vm.watchlist.collectAsState()
    val h = remember(quotes, positions, divs, acct, info) { vm.holdings(positions, divs, acct, info).firstOrNull { it.ticker.id == ticker.id } }
    val q = quotes[vm.provider.symbolFor(ticker)]
    var range by remember { mutableStateOf(Range.Y1) }
    var series by remember { mutableStateOf<List<Pt>>(emptyList()) }
    var showAlert by remember { mutableStateOf(false) }
    LaunchedEffect(ticker, range) {
        series = emptyList()
        series = runCatching { vm.provider.history(vm.provider.symbolFor(ticker), range) }.getOrDefault(emptyList())
    }
    val onWatch = watch.any { it.ticker.id == ticker.id }
    val alert = watch.firstOrNull { it.ticker.id == ticker.id }?.alert

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = C.text) }
            Column {
                T(ticker.display, 18.sp, weight = FontWeight.Bold)
                T("${h?.name ?: q?.name ?: ""} · ${ticker.exchangeLabel} · ${if (ticker.market == "CA") "CAD" else "USD"}", 12.sp, C.muted, maxLines = 1)
            }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            T(price(q?.price ?: h?.price).let { if (it == "—") it else "$$it" }, 34.sp, weight = FontWeight.Bold, num = true)
            T("${q?.change?.let { money(it, true) } ?: "—"} (${pct(q?.changePct)}) today", 14.sp, C.gain(q?.changePct), FontWeight.SemiBold, num = true)
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                if (series.size < 2) T("Loading chart…", 12.sp, C.muted)
                else LineChart(series, Modifier.fillMaxWidth().height(150.dp),
                    if (series.last().v >= series.first().v) C.up else C.down, 2.2.dp, baseline = h?.avgCost)
            }
            if (h?.avgCost != null) T("Dashed line: your average cost ${price(h.avgCost)}", 11.sp, C.accent, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Range.entries.forEach { r -> Pill(r == range, r.label, { range = r }) }
            }
        }

        if (h != null) {
            Card(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                T("Your position", 15.sp, weight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth()) {
                    Stat("Shares", qty(h.units), modifier = Modifier.weight(1f))
                    Stat("Avg cost / share", h.avgCost?.let { price(it) + " " + h.currency } ?: "—", modifier = Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    Stat("Cost basis (CAD)", money(h.costCad), modifier = Modifier.weight(1f))
                    Stat("Market value (CAD)", money(h.valueCad), modifier = Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    Stat("Price gain", money(h.priceGainCad, true), C.gain(h.priceGainCad), Modifier.weight(1f))
                    Stat("Divs on shares held", money(h.currentDividendsCad, true), C.accent, Modifier.weight(1f))
                }
                HorizontalDivider(color = C.border)
                val tot = h.totalGainCad(true)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T("Total return", 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    T("${money(tot, true)} (${pct(if (h.costCad > 0) tot / h.costCad * 100 else null)})", 16.sp, C.gain(tot), FontWeight.Bold, num = true)
                }
                T("Price gain + dividends on the shares you hold, divided by cost basis." +
                    if (h.currency == "USD") " USD amounts converted at today's rate." else "", 12.sp, C.muted)
                if (h.soldDividendsCad > 0.5) T("Not counted: ${money(h.soldDividendsCad)} paid on shares you've since sold.", 12.sp, C.muted)
            }

            Card(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
                T("Dividend income", 15.sp, weight = FontWeight.SemiBold)
                val cutoff = LocalDate.now().minusYears(1).toString()
                val ttm = h.dividends.filter { it.date >= cutoff }.sumOf { vm.toCad(it.amount, it.currency) }
                Row(Modifier.fillMaxWidth()) {
                    Stat("Last 12 months", money(ttm), modifier = Modifier.weight(1f))
                    Stat("Yield on cost", if (h.costCad > 0) pct(ttm / h.costCad * 100).removePrefix("+") else "—", modifier = Modifier.weight(1f))
                    Stat("Payments", h.dividends.size.toString(), modifier = Modifier.weight(1f))
                }
                if (h.dividends.isEmpty()) T("No dividend payments found for this holding.", 13.sp, C.muted)
                h.dividends.take(24).forEach { d ->
                    HorizontalDivider(color = C.border)
                    Row(Modifier.fillMaxWidth()) {
                        T(d.date, 13.sp, C.textSoft, modifier = Modifier.weight(1f))
                        T("${price(d.amount)} ${d.currency}", 13.sp, C.accent, FontWeight.SemiBold, num = true)
                    }
                }
                if (h.dividends.size > 24) T("+ ${h.dividends.size - 24} earlier payments", 12.sp, C.muted)
            }
        }

        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { if (onWatch) vm.removeWatch(ticker) else vm.addWatch(if (ticker.market == "CA") "${ticker.base}.${ticker.venue}" else ticker.base) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(if (onWatch) "On watchlist ✓" else "Add to watchlist", color = C.text) }
            Button(
                onClick = { showAlert = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accentBg, contentColor = C.accentText),
            ) { Text(if (alert != null) "Alert ${price(alert)}" else "Set price alert") }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (showAlert) AlertDialogFor(ticker.display, alert, q?.price, onDismiss = { showAlert = false }) { v ->
        vm.setAlert(ticker, v); showAlert = false
    }
}

@Composable
fun AlertDialogFor(sym: String, current: Double?, last: Double?, onDismiss: () -> Unit, onSave: (Double?) -> Unit) {
    var text by remember { mutableStateOf(current?.let { price(it).replace(",", "") } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Price alert for $sym") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("You'll get a notification when the price crosses this level. The app checks about every 15 minutes." +
                    (last?.let { " Last price: ${price(it)}." } ?: ""), fontSize = 13.sp)
                OutlinedTextField(text, { text = it }, label = { Text("Alert price") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = { TextButton(onClick = { text.toDoubleOrNull()?.let(onSave) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
