package com.esquemaon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.esquemaon.*
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Ponte fina entre as telas e o controlador: as telas só observam [state] e ouvem os avisos. */
class AppVm : ViewModel() {
    val state: StateFlow<Snap> = Session.state
    val notices: SharedFlow<String> = Session.notices
    val goTab: SharedFlow<Int> = Session.goTab
}

private enum class Tab(val label: Int, val icon: ImageVector) {
    RADAR(R.string.tab_radar, Icons.Outlined.Radar),
    CREW(R.string.tab_crew, Icons.Outlined.Groups),
    ESQUEMAS(R.string.tab_esquemas, Icons.Outlined.FavoriteBorder),
    ME(R.string.tab_me, Icons.Outlined.Person),
}

@Composable
fun AppRoot(vm: AppVm = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var onboarded by remember { mutableStateOf(Prefs.getBool("onboarded", false)) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.notices.collect { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(it) } }
    LaunchedEffect(Unit) { vm.goTab.collect { if (it in Tab.entries.indices) tab = it } }
    LaunchedEffect(s.role?.id) { if (s.role != null) tab = Tab.ESQUEMAS.ordinal }        // encontro começou: a conversa abre sozinha
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); Places.beat() } }

    if (!onboarded) {
        Box(Modifier.fillMaxSize().background(Eo.Bg).statusBarsPadding()) {
            Onboarding { Prefs.putBool("onboarded", true); onboarded = true; tab = if (s.ready.ok) 0 else Tab.ME.ordinal }
        }
        return
    }
    Scaffold(
        containerColor = Eo.Bg,
        snackbarHost = { SnackbarHost(snack) { Snackbar(it, containerColor = Eo.Elev, contentColor = Eo.Text) } },
        bottomBar = {
            NavigationBar(containerColor = Eo.Card) {
                Tab.entries.forEach { t ->
                    val n = when (t) { Tab.ESQUEMAS -> s.badge; else -> 0 }
                    val label = stringResource(t.label)
                    NavigationBarItem(
                        selected = tab == t.ordinal, onClick = { tab = t.ordinal },
                        icon = {
                            BadgedBox(badge = { if (n > 0) Badge(containerColor = Eo.On, contentColor = Eo.Bg) { Text("$n") } }) {
                                Icon(t.icon, contentDescription = if (n > 0) stringResource(R.string.cd_tab_badge, label, n) else label)
                            }
                        },
                        label = { Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Eo.Bg, selectedTextColor = Eo.On, indicatorColor = Eo.On, unselectedIconColor = Eo.Text2, unselectedTextColor = Eo.Text2),
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SimBanner()
            FollowUp()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (Tab.entries[tab]) {
                    Tab.RADAR -> RadarTab(s)
                    Tab.CREW -> CrewTab(s)
                    Tab.ESQUEMAS -> EsquemasTab(s)
                    Tab.ME -> MeTab(s)
                }
            }
        }
    }
}

/** Faixa fixa enquanto o simulador (ferramenta de teste) está ligado: tudo o que aparece é de mentira. */
@Composable
private fun SimBanner() {
    if (!Places.sim) return
    Row(Modifier.fillMaxWidth().background(Eo.Danger.copy(alpha = 0.9f)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.sim_banner), color = Eo.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.sim_off), color = Eo.Text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Places.toggleSim(false) }.padding(8.dp))
    }
}
