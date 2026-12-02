package com.brightwick.portfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.brightwick.portfolio.data.AccountSummary
import com.brightwick.portfolio.data.AppViewModel
import kotlin.math.abs

/** Pick any Wealthsimple accounts (or all of them) and paper accounts, and compare their returns side by side. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompareScreen(vm: AppViewModel) {
    val quotes by vm.quotes.collectAsState()
    val positions by vm.positions.collectAsState()
    val divs by vm.dividends.collectAsState()
    val info by vm.divInfo.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val paper by vm.paper.collectAsState()
    var selected by rememberSaveable { mutableStateOf(vm.store.compareSelection) }

    // Everything that can be compared, in a stable order: all Wealthsimple, each account, then paper accounts.
    val all: List<AccountSummary> = remember(quotes, positions, divs, info, accounts, paper) {
        buildList {
            if (positions.isNotEmpty()) add(vm.realSummary(null))
            accounts.forEach { add(vm.realSummary(it.id)) }
            paper.forEach { add(vm.paperSummary(it).first) }
        }
    }
    // First visit: start with every real account and every paper account ticked.
    val chosen = if (selected.isEmpty()) all.filter { it.key != "ws:all" }.map { it.key }.toSet() else selected
    val shown = all.filter { it.key in chosen }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
            T("Compare", 22.sp, weight = FontWeight.Bold)
            T("Tap accounts to add or remove them.", 12.sp, C.muted)
        }
        FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chip = FilterChipDefaults.filterChipColors(selectedContainerColor = C.accentBg, selectedLabelColor = C.accentText, labelColor = C.textSoft)
            all.forEach { s ->
                FilterChip(
                    s.key in chosen,
                    {
                        selected = if (s.key in chosen) chosen - s.key else chosen + s.key
                        vm.store.compareSelection = selected
                    },
                    { Text(if (s.kind == "Paper") "${s.name} (paper)" else s.name) },
                    colors = chip,
                )
            }
        }
        if (all.isEmpty()) {
            T("Sync Wealthsimple or create a paper account to compare.", 13.sp, C.muted, modifier = Modifier.padding(20.dp))
        } else if (shown.isEmpty()) {
            T("Pick at least one account above.", 13.sp, C.muted, modifier = Modifier.padding(20.dp))
        } else {

        // Total return % at a glance.
        Card(Modifier.padding(horizontal = 20.dp)) {
            T("Total return %", 15.sp, weight = FontWeight.Bold)
            val mx = shown.maxOf { abs(it.totalReturnPct ?: 0.0) }.takeIf { it > 0 } ?: 1.0
            shown.sortedByDescending { it.totalReturnPct ?: -1e9 }.forEach { s ->
                val p = s.totalReturnPct ?: 0.0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(s.name, 12.sp, C.textSoft, maxLines = 1, modifier = Modifier.width(110.dp))
                    Box(Modifier.weight(1f).height(14.dp)) {
                        Box(Modifier.fillMaxWidth((abs(p) / mx).toFloat().coerceIn(0.02f, 1f)).height(14.dp)
                            .background(if (p >= 0) C.up else C.down, RoundedCornerShape(4.dp)))
                    }
                    T(pct(s.totalReturnPct), 12.sp, C.gain(p), FontWeight.SemiBold, num = true, modifier = Modifier.padding(start = 8.dp).width(66.dp))
                }
            }
        }

        shown.forEach { s ->
            Card(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(s.name, 16.sp, weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                    T(s.kind, 11.sp, if (s.kind == "Paper") C.warn else C.muted)
                }
                Row(Modifier.fillMaxWidth()) {
                    Stat("Total invested", money(s.invested), modifier = Modifier.weight(1f))
                    Stat("Current value", money(s.value), modifier = Modifier.weight(1f))
                }
                HorizontalDivider(color = C.border)
                Row(Modifier.fillMaxWidth()) {
                    Stat("Price return", money(s.priceReturn, true), C.gain(s.priceReturn), Modifier.weight(1f))
                    Stat("Price return %", pct(s.priceReturnPct), C.gain(s.priceReturn), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    Stat("Total return", money(s.totalReturn, true), C.gain(s.totalReturn), Modifier.weight(1f))
                    Stat("Total return %", pct(s.totalReturnPct), C.gain(s.totalReturn), Modifier.weight(1f))
                }
            }
        }
        }
        T("Total invested is the cost of the shares each account holds now. Total return adds distributions earned on those shares, plus realized gains on paper-account sales. U.S. amounts are converted to CAD at today's rate.",
            11.sp, C.muted, modifier = Modifier.padding(20.dp))
    }
}
