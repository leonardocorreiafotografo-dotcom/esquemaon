package com.esquemaon

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Session.init(this)
        setContent { EsquemaTheme { AppRoot() } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    PLACE("Radar", Icons.Outlined.Place),
    INBOX("Recebidos", Icons.Outlined.FavoriteBorder),
    PROFILE("Perfil", Icons.Outlined.Person),
    SETTINGS("Ajustes", Icons.Outlined.Settings),
}

@Composable
fun AppRoot() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Session.goTab) { if (Session.goTab >= 0) { tab = Session.goTab; Session.goTab = -1 } }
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
                            val n = if (t == Tab.INBOX) (Session.engine?.let { it.inbox.visible().size + it.intros.pending().size } ?: 0) else 0
                            androidx.compose.material3.BadgedBox(badge = { if (n > 0) androidx.compose.material3.Badge(containerColor = Eo.On, contentColor = Eo.Bg) { Text("$n") } }) {
                                Icon(t.icon, contentDescription = t.label)
                            }
                        },
                        label = { Text(t.label) },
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
        Box(Modifier.fillMaxSize().padding(padding)) {
            Session.tick.let { }
            if (Session.engine?.role != null) RoleScreen() else when (tabs[tab]) {
                Tab.PLACE -> PlaceScreen()
                Tab.INBOX -> InboxScreen()
                Tab.PROFILE -> ProfileScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
}
