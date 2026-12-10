package com.esquemaon

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onResume() { super.onResume(); Session.foreground = true; if (Session.started) Session.refreshRadar() }
    override fun onPause() { super.onPause(); Session.foreground = false }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getIntExtra("tab", -1).takeIf { it >= 0 }?.let { Session.goTab = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        // guarda o erro que derrubar o app, para aparecer em Ajustes e dar para consertar
        val antigo = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, ex ->
            try { Prefs.putStringNow("last_crash", (ex.javaClass.name + ": " + ex.message + "\n" + ex.stackTrace.take(14).joinToString("\n") + (ex.cause?.let { "\nCausa: " + it.javaClass.name + ": " + it.message + "\n" + it.stackTrace.take(8).joinToString("\n") } ?: "")).take(2500)) } catch (_: Throwable) { }
            antigo?.uncaughtException(t, ex)
        }
        Session.init(this)
        intent?.getIntExtra("tab", -1)?.takeIf { it >= 0 }?.let { Session.goTab = it }
        setContent { EsquemaTheme { AppRoot() } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    MAP("Onde rola", Icons.Outlined.Map),
    PLACE("Quem está aqui", Icons.Outlined.Place),
    INBOX("Recebidos", Icons.Outlined.FavoriteBorder),
    PROFILE("Perfil", Icons.Outlined.Person),
    SETTINGS("Ajustes", Icons.Outlined.Settings),
}

@Composable
private fun EsquemaSurface(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().statusBarsPadding()) { content() }
}

@Composable
fun AppRoot() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var wizard by rememberSaveable { mutableStateOf(true) }
    // Session.goTab conta a partir do Radar (0); o Mapa é a primeira aba da barra
    androidx.compose.runtime.LaunchedEffect(Session.goTab) { if (Session.goTab >= 0) { tab = Session.goTab + 1; Session.goTab = -1 } }
    androidx.compose.runtime.LaunchedEffect(Session.on) { if (Session.on) { wizard = false; tab = 1 } }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); Places.beat() } }
    if (wizard && !Session.on && !Session.offToday()) { EsquemaSurface { StartScreen { wizard = false } }; return }
    val tabs = Tab.values()
    Scaffold(
        containerColor = Eo.Bg,
        bottomBar = {
            NavigationBar(containerColor = Eo.Card) {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = {
                            val n = if (t == Tab.INBOX) (Session.engine?.let { it.inbox.visible().size + it.intros.pending().size + it.sender.list().count { o -> o.state == com.esquemaon.core.OutState.ACEITO } } ?: 0) else 0
                            val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "p").animateFloat(1f, 1.25f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "s")
                            androidx.compose.material3.BadgedBox(badge = { if (n > 0) androidx.compose.material3.Badge(containerColor = Eo.On, contentColor = Eo.Bg) { Text("$n") } }) {
                                Icon(t.icon, contentDescription = t.label, tint = if (n > 0 && tab != i) Eo.On else androidx.compose.ui.graphics.Color.Unspecified,
                                    modifier = if (n > 0 && tab != i) Modifier.graphicsLayer { scaleX = pulse.value; scaleY = pulse.value } else Modifier)
                            }
                        },
                        label = { Text(t.label, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Eo.Bg,
                            selectedTextColor = Eo.On,
                            indicatorColor = Eo.On,
                            unselectedIconColor = Eo.Text2,
                            unselectedTextColor = Eo.Text2,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
          SimBanner()
          FollowUp()
          Box(Modifier.weight(1f).fillMaxWidth()) {
            Session.tick.let { }
            if (Session.engine?.role != null) RoleScreen() else when (tabs[tab]) {
                Tab.MAP -> MapScreen()
                Tab.PLACE -> PlaceScreen()
                Tab.INBOX -> InboxScreen()
                Tab.PROFILE -> ProfileScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
          }
        }
    }
}
