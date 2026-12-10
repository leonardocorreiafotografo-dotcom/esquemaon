package com.esquemaon

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.esquemaon.mesh.Peer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Todas as fotos da pessoa (desliza para o lado ou toca nas miniaturas) + dados do perfil. Pede as fotos e insiste até chegarem. */
@Composable
fun PeerProfile(m: Peer) {
    Session.tick.let { }
    val e = Session.engine
    LaunchedEffect(m.pseudo) {
        repeat(8) {
            if (m.photos.count { it.isNotEmpty() } > 0) return@LaunchedEffect
            e?.askPhotos(m, true); delay(8_000)
        }
    }
    val shown = m.photos.toList().filter { it.isNotEmpty() }.ifEmpty { listOfNotNull(m.thumb) }
    val total = shown.size.coerceAtLeast(1)
    val pager = rememberPagerState(pageCount = { total })
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(18.dp)).background(Eo.Bg)) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            val b = shown.getOrNull(i)
            val bmp = remember(b) { Photos.decode(b) }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (bmp != null) Image(bmp.asImageBitmap(), m.nick, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text("Carregando foto…", color = Eo.Text2)
            }
        }
        if (shown.size > 1) Row(Modifier.align(Alignment.BottomCenter).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.indices.forEach { i ->
                Box(Modifier.size(if (i == pager.currentPage) 10.dp else 7.dp).clip(CircleShape).background(if (i == pager.currentPage) Eo.On else Eo.Text2))
            }
        }
    }
    if (shown.size > 1) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEachIndexed { i, b ->
                Box(Modifier.clickable { scope.launch { try { pager.animateScrollToPage(i.coerceIn(0, total - 1)) } catch (_: Exception) { } } }) {
                    Avatar(b, "${i + 1}", 48.dp, ring = if (i == pager.currentPage) Eo.On else Eo.Border)
                }
            }
        }
    } else if (m.photos.none { it.isNotEmpty() }) Text("Buscando as outras fotos…", color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    Spacer(Modifier.height(10.dp))
    Text("${m.nick.ifBlank { "Sem apelido" }} · ${m.card.gender.label} · ${m.card.age.label}", color = Eo.Text, fontSize = 18.sp)
    if (m.phrase.isNotBlank()) Text("\u201c${m.phrase}\u201d", color = Eo.Text2, fontSize = 14.sp)
    Text("Quer: ${m.card.intent.label}", color = Eo.On, fontSize = 13.sp)
}
