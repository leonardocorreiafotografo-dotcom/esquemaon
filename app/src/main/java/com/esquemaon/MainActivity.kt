package com.esquemaon

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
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
        setContent { EsquemaTheme { AppRoot() } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    PLACE("Lugar", Icons.Outlined.Place),
    PROFILE("Perfil", Icons.Outlined.Person),
    SETTINGS("Ajustes", Icons.Outlined.Settings),
}

@Composable
fun AppRoot() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = Tab.values()
    Scaffold(
        containerColor = Eo.Bg,
        bottomBar = {
            NavigationBar(containerColor = Eo.Card) {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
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
            when (tabs[tab]) {
                Tab.PLACE -> Placeholder("Lugar")
                Tab.PROFILE -> Placeholder("Perfil")
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun Placeholder(title: String) {
    Column(Modifier.padding(16.dp)) {
        Text(title, color = Eo.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
}
