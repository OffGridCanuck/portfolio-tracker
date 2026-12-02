package com.brightwick.portfolio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brightwick.portfolio.data.AccountSummary
import com.brightwick.portfolio.data.AppViewModel
import com.brightwick.portfolio.data.PaperAccount
import com.brightwick.portfolio.data.Quote
import com.brightwick.portfolio.data.SecurityHit
import com.brightwick.portfolio.data.SecuritySearch
import com.brightwick.portfolio.data.Ticker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Paper tab: a list of paper accounts, or one account when [openId] is set. */
@Composable
fun PaperScreen(vm: AppViewModel, onOpen: (Ticker) -> Unit) {
    val accounts by vm.paper.collectAsState()
    val quotes by vm.quotes.collectAsState()
    val info by vm.divInfo.collectAsState()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val open = accounts.firstOrNull { it.id == openId }

    if (open != null) {
        PaperAccountScreen(vm, open, onBack = { openId = null }, onOpen = onOpen)
        return
    }

    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Paper trading", 22.sp, weight = FontWeight.Bold)
                    T("Practice accounts at live prices. No real money.", 12.sp, C.muted)
                }
                IconButton(onClick = { creating = true }) { Icon(Icons.Filled.Add, "New paper account", tint = C.text) }
            }
        }
        if (accounts.isEmpty()) item {
            Card(Modifier.padding(20.dp)) {
                T("No paper accounts yet", 16.sp, weight = FontWeight.SemiBold)
                T("Create one, give it a name, then search for a stock or ETF and buy at the live price.", 13.sp, C.muted)
                Button(onClick = { creating = true }) { Text("New paper account") }
            }
        }
        items(accounts, key = { it.id }) { a ->
            val s = remember(a, quotes, info) { vm.paperSummary(a).first }
            Column(Modifier.padding(horizontal = 20.dp)) {
                HorizontalDivider(color = C.line)
                Row(Modifier.fillMaxWidth().clickable { openId = a.id }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(a.name, 16.sp, weight = FontWeight.Bold, maxLines = 1)
                        T("${a.trades.size} trades · invested ${money(s.invested)}", 12.sp, C.muted, num = true)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        T(money(s.value), 15.sp, weight = FontWeight.SemiBold, num = true)
                        T("${money(s.totalReturn, true)} (${pct(s.totalReturnPct)})", 12.sp, C.gain(s.totalReturn), FontWeight.SemiBold, num = true)
                    }
                }
            }
        }
    }

    if (creating) NameDialog("New paper account", "", "Create", { creating = false }) { name ->
        creating = false; openId = vm.createPaper(name)
    }
}

@Composable
private fun PaperAccountScreen(vm: AppViewModel, a: PaperAccount, onBack: () -> Unit, onOpen: (Ticker) -> Unit) {
    BackHandler(onBack = onBack)
    val quotes by vm.quotes.collectAsState()
    val info by vm.divInfo.collectAsState()
    val (s, rows) = remember(a, quotes, info) { vm.paperSummary(a) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var trading by remember { mutableStateOf<Ticker?>(null) }
    var searching by remember { mutableStateOf(false) }
    val fmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.CANADA)

    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = C.text) }
                Column(Modifier.weight(1f)) {
                    T(a.name, 20.sp, weight = FontWeight.Bold, maxLines = 1)
                    T("Paper account", 12.sp, C.muted)
                }
                IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, "Rename account", tint = C.muted) }
            }
        }
        item { SummaryCard(s, Modifier.padding(horizontal = 20.dp)) }
        item {
            Button(
                onClick = { searching = true },
                modifier = Modifier.fillMaxWidth().padding(20.dp).heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accentBg, contentColor = C.accentText),
            ) { Icon(Icons.Filled.Add, null); Spacer(Modifier.padding(4.dp)); Text("Buy a stock or ETF") }
        }
        if (rows.any { it.first.units > 0 }) item { SectionTitle("Holdings", Modifier.padding(horizontal = 20.dp)) }
        items(rows.filter { it.first.units > 0 }, key = { it.first.ticker.id }) { (p, v) ->
            val q = vm.quoteFor(p.ticker)
            val cost = vm.toCad(p.costNative, p.currency)
            Column(Modifier.padding(horizontal = 20.dp)) {
                HorizontalDivider(color = C.line)
                Column(Modifier.fillMaxWidth().clickable { trading = p.ticker }.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        T(p.ticker.display, 15.sp, weight = FontWeight.Bold)
                        T("  ${qty(p.units)} sh" + if (p.currency == "USD") " · USD" else "", 12.sp, C.muted, num = true, modifier = Modifier.weight(1f))
                        T(money(v), 15.sp, weight = FontWeight.SemiBold, num = true)
                    }
                    Row(Modifier.fillMaxWidth()) {
                        T("avg ${p.avgCost?.let { price(it) } ?: "—"} · now ${price(q?.price)}", 12.sp, C.muted, num = true, modifier = Modifier.weight(1f))
                        T("${money(v - cost, true)} (${pct(if (cost > 0) (v - cost) / cost * 100 else null)})", 12.sp, C.gain(v - cost), FontWeight.SemiBold, num = true)
                    }
                    T("${pct(q?.changePct)} today · tap to buy or sell", 12.sp, C.gain(q?.changePct), num = true)
                }
            }
        }
        if (a.trades.isNotEmpty()) item { SectionTitle("Trades", Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) }
        items(a.trades.sortedByDescending { it.time }, key = { it.id }) { t ->
            Column(Modifier.padding(horizontal = 20.dp)) {
                HorizontalDivider(color = C.line)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("${if (t.buy) "Bought" else "Sold"} ${qty(t.qty)} ${t.ticker.display} @ ${price(t.price)} ${t.currency}", 13.sp, if (t.buy) C.text else C.warn, FontWeight.SemiBold, num = true, maxLines = 1)
                        T(t.date.format(fmt) + " · " + money(t.qty * t.price).removePrefix("$").let { "$it ${t.currency}" }, 12.sp, C.muted, num = true)
                    }
                    IconButton(onClick = { vm.deleteTrade(a.id, t.id) }) { Icon(Icons.Filled.Close, "Undo this trade", tint = C.muted) }
                }
            }
        }
        item {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Returns include estimated distributions: each ex-date after you bought pays on the shares you held. Sells use the average cost of your shares.", 11.sp, C.muted)
                TextButton(onClick = { deleting = true }) { Text("Delete this paper account", color = C.down) }
            }
        }
    }

    if (searching) SearchDialog(onDismiss = { searching = false }) { hit -> searching = false; trading = hit.ticker; vm.rememberName(hit) }
    trading?.let { t ->
        val held = rows.firstOrNull { it.first.ticker.id == t.id }?.first?.units ?: 0.0
        TradeDialog(vm, a, t, held, onDismiss = { trading = null })
    }
    if (renaming) NameDialog("Rename account", a.name, "Save", { renaming = false }) { renaming = false; vm.renamePaper(a.id, it) }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete ${a.name}?") },
        text = { Text("This removes the paper account and all its trades. It can't be undone.") },
        confirmButton = { TextButton(onClick = { deleting = false; vm.deletePaper(a.id); onBack() }) { Text("Delete", color = C.down) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )
}

@Composable
fun SummaryCard(s: AccountSummary, modifier: Modifier = Modifier) {
    Card(modifier) {
        Row(Modifier.fillMaxWidth()) {
            Stat("Invested", money(s.invested), modifier = Modifier.weight(1f))
            Stat("Current value", money(s.value), modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth()) {
            Stat("Price return", "${money(s.priceReturn, true)} (${pct(s.priceReturnPct)})", C.gain(s.priceReturn), Modifier.weight(1f))
            Stat("Total return", "${money(s.totalReturn, true)} (${pct(s.totalReturnPct)})", C.gain(s.totalReturn), Modifier.weight(1f))
        }
        if (s.dividends > 0.005 || s.realized != 0.0) {
            T(buildString {
                if (s.dividends > 0.005) append("Distributions ${money(s.dividends)}")
                if (s.realized != 0.0) { if (isNotEmpty()) append(" · "); append("realized ${money(s.realized, true)}") }
            }, 12.sp, C.muted, num = true)
        }
    }
}

@Composable
private fun SearchDialog(onDismiss: () -> Unit, onPick: (SecurityHit) -> Unit) {
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SecurityHit>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(q) {
        if (q.trim().length < 1) { hits = emptyList(); return@LaunchedEffect }
        delay(350) // wait for typing to pause
        loading = true
        runCatching { SecuritySearch.search(q) }
            .onSuccess { hits = it; error = if (it.isEmpty()) "No stocks or ETFs found." else null }
            .onFailure { error = "Search failed: ${it.message?.take(80)}" }
        loading = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Find a security") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Symbol or name") }, placeholder = { Text("e.g. QDAY, Enbridge, AAPL") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Search, autoCorrectEnabled = false),
                )
                if (loading) CircularProgressIndicator(Modifier.padding(8.dp), color = C.accent)
                error?.let { T(it, 12.sp, C.warn) }
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(hits, key = { it.symbol }) { h ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(h) }.padding(vertical = 10.dp)) {
                            Row {
                                T(h.ticker.display, 15.sp, weight = FontWeight.Bold)
                                T("  ${h.exchange} · ${h.type.lowercase().replaceFirstChar { it.uppercase() }}", 12.sp, C.muted)
                            }
                            T(h.name, 12.sp, C.muted, maxLines = 1)
                        }
                        HorizontalDivider(color = C.line)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TradeDialog(vm: AppViewModel, a: PaperAccount, t: Ticker, held: Double, onDismiss: () -> Unit) {
    var quote by remember { mutableStateOf<Quote?>(null) }
    var loading by remember { mutableStateOf(true) }
    var buy by remember { mutableStateOf(true) }
    var qtyText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun refresh() { scope.launch { loading = true; quote = vm.liveQuote(t); loading = false } }
    LaunchedEffect(t) { refresh() }
    val q = quote
    val n = qtyText.toDoubleOrNull()
    val cur = q?.currency?.uppercase() ?: if (t.market == "CA") "CAD" else "USD"
    val name = vm.nameFor(t) ?: q?.name ?: ""

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${t.display} · ${a.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (name.isNotBlank()) T(name, 13.sp, C.muted, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Live price", 12.sp, C.muted)
                        T(if (q != null) "${price(q.price)} $cur" else if (loading) "Loading…" else "Unavailable", 20.sp, weight = FontWeight.Bold, num = true)
                        if (q != null) T("${pct(q.changePct)} today", 12.sp, C.gain(q.changePct), num = true)
                    }
                    TextButton(onClick = { refresh() }) { Text("Refresh") }
                }
                Row(Modifier.fillMaxWidth().background(C.surface, RoundedCornerShape(12.dp)).padding(4.dp)) {
                    Pill(buy, "Buy", { buy = true }, Modifier.weight(1f))
                    Pill(!buy, "Sell", { buy = false }, Modifier.weight(1f))
                }
                OutlinedTextField(
                    qtyText, { qtyText = it.filter { c -> c.isDigit() || c == '.' }; error = null }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("Quantity (shares)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(),
                )
                if (!buy) T("You hold ${qty(held)} shares here.", 12.sp, C.muted, num = true)
                if (q != null && n != null && n > 0) {
                    T("${if (buy) "Cost" else "Proceeds"}: ${price(n * q.price)} $cur" +
                        if (cur == "USD") " (≈ ${money(vm.toCad(n * q.price, "USD"))})" else "", 14.sp, weight = FontWeight.SemiBold, num = true)
                }
                error?.let { T(it, 12.sp, C.warn) }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(
                enabled = q != null && n != null && n > 0,
                onClick = {
                    val qq = q ?: return@TextButton
                    error = vm.paperTrade(a.id, t, name, buy, n ?: 0.0, qq.price, cur)
                    if (error == null) onDismiss()
                },
            ) { Text(if (buy) "Buy at live price" else "Sell at live price") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NameDialog(title: String, initial: String, action: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Account name") }, placeholder = { Text("e.g. Covered-call test") })
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
