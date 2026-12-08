package com.esquemaon

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Quem se interessou por mim, pedidos de esquema de amigo e meus interesses aguardando. */
@Composable
fun InboxScreen() {
    Session.tick.let { }
    Column(Modifier.fillMaxSize()) {
        Text("Recebidos", color = Eo.Text, fontSize = 24.sp, modifier = Modifier.padding(start = 16.dp, top = 16.dp))
        if (Session.engine == null || !Session.on) {
            Text("Fique ON no Radar para receber interesses.", color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
            return
        }
        InboxContent(full = true)
    }
}
