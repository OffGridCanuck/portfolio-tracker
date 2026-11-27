package com.brightwick.portfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brightwick.portfolio.data.AppViewModel
import com.brightwick.portfolio.data.Ticker

@Composable
fun WatchlistScreen(vm: AppViewModel, onOpen: (Ticker) -> Unit) {
    val quotes by vm.quotes.collectAsState()
    val watch by vm.watchlist.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf("mine") }
    val p = vm.provider

    fun add() { error = vm.addWatch(query); if (error == null) query = "" }

    val rows = watch.map { it to quotes[p.symbolFor(it.ticker)] }.let { l ->
        when (sort) {
            "chg" -> l.sortedByDescending { it.second?.changePct ?: -999.0 }
            "az" -> l.sortedBy { it.first.ticker.display }
            else -> l
        }
    }

    LazyColumn(Modifier.fillMaxWidth()) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                T("Watchlist", 22.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                T("${watch.size} ${if (watch.size == 1) "symbol" else "symbols"}", 12.sp, C.muted)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    query, { query = it; error = null }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("e.g. TD.TO or AAPL", fontSize = 14.sp) },
                    label = { Text("Add symbol") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                )
                Button(onClick = { add() }, modifier = Modifier.heightIn(min = 52.dp).padding(top = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = C.accentBg, contentColor = C.accentText)) { Text("Add") }
            }
            T(error ?: "Add .TO for TSX (ENB.TO) or .NE for Cboe Canada/NEO (QDAY.NE); plain symbols are U.S.", 12.sp, if (error != null) C.warn else C.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                T("Sort", 12.sp, C.muted, modifier = Modifier.padding(end = 4.dp))
                Pill(sort == "mine", "My order", { sort = "mine" })
                Pill(sort == "chg", "% change", { sort = "chg" })
                Pill(sort == "az", "A–Z", { sort = "az" })
            }
        }
        if (rows.isEmpty()) item {
            T("Your watchlist is empty. Add a symbol above.", 14.sp, C.muted, modifier = Modifier.padding(40.dp))
        }
        items(rows, key = { it.first.ticker.id }) { (w, q) ->
            Column(Modifier.padding(horizontal = 20.dp)) {
                HorizontalDivider(color = C.line)
                Row(Modifier.fillMaxWidth().clickable { onOpen(w.ticker) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            T(w.ticker.display, 15.sp, weight = FontWeight.Bold)
                            if (w.ticker.market == "CA") T(w.ticker.exchangeLabel, 10.sp, C.muted)
                            if (w.alert != null) Box(Modifier.background(C.warnBg, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                T("Alert ${if (w.alertAbove) "≥" else "≤"} ${price(w.alert)}", 11.sp, C.warn, FontWeight.SemiBold)
                            }
                        }
                        T(q?.name ?: if (q == null) "Waiting for a quote…" else "", 12.sp, C.muted, maxLines = 1)
                        if (q?.low52 != null && q.high52 != null && q.high52 > q.low52) {
                            val frac = ((q.price - q.low52) / (q.high52 - q.low52)).coerceIn(0.0, 1.0).toFloat()
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                T(price(q.low52, 0), 10.sp, C.muted, num = true)
                                Box(Modifier.width(90.dp).height(10.dp), contentAlignment = Alignment.CenterStart) {
                                    Box(Modifier.fillMaxWidth().height(4.dp).background(C.border, RoundedCornerShape(2.dp)))
                                    Box(Modifier.offset(x = (80 * frac).dp).size(10.dp).background(C.textSoft, CircleShape))
                                }
                                T(price(q.high52, 0), 10.sp, C.muted, num = true)
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        T(price(q?.price), 15.sp, weight = FontWeight.SemiBold, num = true)
                        T(pct(q?.changePct), 12.sp, C.gain(q?.changePct), FontWeight.SemiBold, num = true)
                    }
                    IconButton(onClick = { vm.removeWatch(w.ticker) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove ${w.ticker.display}", tint = C.muted)
                    }
                }
            }
        }
        item {
            T("Bar shows where today's price sits in its 52-week range. Tap a symbol to set a price alert.", 11.sp, C.muted,
                modifier = Modifier.padding(20.dp))
        }
    }
}
