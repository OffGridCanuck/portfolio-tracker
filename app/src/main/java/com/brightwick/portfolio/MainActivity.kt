package com.brightwick.portfolio

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.brightwick.portfolio.data.AlertWorker
import com.brightwick.portfolio.data.AppViewModel
import com.brightwick.portfolio.data.Ticker
import com.brightwick.portfolio.ui.AppTheme
import com.brightwick.portfolio.ui.C
import com.brightwick.portfolio.ui.HoldingScreen
import com.brightwick.portfolio.ui.MarketsScreen
import com.brightwick.portfolio.ui.PortfolioScreen
import com.brightwick.portfolio.ui.SettingsScreen
import com.brightwick.portfolio.ui.PaperScreen
import com.brightwick.portfolio.ui.CompareScreen
import com.brightwick.portfolio.ui.WatchlistScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (vm.store.watchlist.any { it.alert != null }) AlertWorker.schedule(this)

        // Live quotes only refresh while the app is on screen, to save battery and data.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { vm.runQuotes() } }

        setContent {
            AppTheme {
                var tab by rememberSaveable { mutableStateOf(0) }
                var detail by rememberSaveable(stateSaver = TickerSaver) { mutableStateOf<Ticker?>(null) }
                Scaffold(
                    containerColor = C.bg,
                    bottomBar = {
                        NavigationBar(containerColor = C.nav) {
                            val colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = C.accent, selectedTextColor = C.accent,
                                unselectedIconColor = C.muted, unselectedTextColor = C.muted, indicatorColor = C.accentBg,
                            )
                            listOf(
                                Triple("Portfolio", Icons.AutoMirrored.Filled.ShowChart, 0), Triple("Markets", Icons.Filled.Public, 1),
                                Triple("Watchlist", Icons.Filled.StarOutline, 2), Triple("Paper", Icons.Filled.Science, 3),
                                Triple("Compare", Icons.Filled.CompareArrows, 4),
                            ).forEach { (label, icon, i) ->
                                NavigationBarItem(
                                    selected = tab == i && detail == null,
                                    onClick = { tab = i; detail = null },
                                    icon = { Icon(icon, contentDescription = null) },
                                    label = { Text(label) }, colors = colors,
                                )
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        val d = detail
                        when {
                            d != null -> HoldingScreen(vm, d) { detail = null }
                            tab == 0 -> PortfolioScreen(vm, onOpen = { detail = it.ticker }, onSettings = { tab = 5 })
                            tab == 1 -> MarketsScreen(vm) { detail = it }
                            tab == 2 -> WatchlistScreen(vm) { detail = it }
                            tab == 3 -> PaperScreen(vm) { detail = it }
                            tab == 4 -> CompareScreen(vm)
                            else -> {
                                androidx.activity.compose.BackHandler { tab = 0 }
                                SettingsScreen(vm)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val TickerSaver = androidx.compose.runtime.saveable.Saver<Ticker?, String>(
    save = { it?.toJson()?.toString() ?: "" },
    restore = { s -> if (s.isEmpty()) null else Ticker.fromJson(org.json.JSONObject(s)) },
)
