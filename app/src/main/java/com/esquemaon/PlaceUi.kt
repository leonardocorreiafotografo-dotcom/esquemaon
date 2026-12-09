package com.esquemaon

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.esquemaon.core.*
import com.esquemaon.mesh.MeshState
import com.esquemaon.mesh.Peer
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

fun btPerms(): Array<String> {
    val l = ArrayList<String>()
    if (Build.VERSION.SDK_INT >= 31) { l += Manifest.permission.BLUETOOTH_SCAN; l += Manifest.permission.BLUETOOTH_ADVERTISE; l += Manifest.permission.BLUETOOTH_CONNECT }
    else l += Manifest.permission.ACCESS_FINE_LOCATION
    if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
    return l.toTypedArray()
}


@Composable
fun PlaceScreen() {
    Session.tick.let { }            // recompõe a cada segundo / mudança
    RadarScreen()
}

// ===================================================================== radar

@Composable
private fun RadarScreen() {
    val ctx = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val btOk = r.filterKeys { it != Manifest.permission.POST_NOTIFICATIONS }.values.all { it }
        if (btOk) { denied = false; Session.startRadar() } else denied = true
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!Session.started) perms.launch(btPerms()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {                  // mapa de fundo: posição e lugares por perto a cada minuto
        while (true) { if (Places.hasPerm(ctx)) Places.refresh(ctx); kotlinx.coroutines.delay(60_000) }
    }

    val e = Session.engine
    if (e == null || !Session.started) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Radar", color = Eo.Text, fontSize = 24.sp)
            EoCard {
                Text(
                    if (denied) "Sem a permissão de Bluetooth o radar não funciona. Os celulares conversam entre si por Bluetooth, sem internet e sem GPS."
                    else "Abrindo o radar…", color = Eo.Text2, fontSize = 14.sp,
                )
                Spacer(Modifier.height(10.dp))
                EoButton("Permitir Bluetooth", { perms.launch(btPerms()) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Bluetooth)
            }
        }
        return
    }

    val place = Session.place
    val on = Session.on
    var filter by remember { mutableStateOf(GridFilter()) }
    var showFilter by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<String?>(null) }
    var hostOpen by remember { mutableStateOf(false) }
    var needProfile by remember { mutableStateOf(false) }
    var placeDlg by remember { mutableStateOf<Place?>(null) }
    var joinDlg by remember { mutableStateOf<Place?>(null) }        // escolher como aparecer antes de entrar

    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val txt = r.contents ?: return@rememberLauncherForActivityResult
        val pl = PlaceCode.decode(txt)
        when {
            pl == null -> Toast.makeText(ctx, "Esse QR não é de um lugar do EsquemaOn.", Toast.LENGTH_LONG).show()
            !PlaceCode.validTonight(pl, ProfileStore.today()) -> Toast.makeText(ctx, "Esse QR é de outra noite. Peça o QR de hoje à casa.", Toast.LENGTH_LONG).show()
            else -> joinDlg = pl
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.logo_esquemaon), "EsquemaOn", Modifier.size(34.dp).clip(CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(place?.name?.ifBlank { "Lugar" } ?: "EsquemaOn", color = Eo.Text, fontSize = 20.sp)
                val online = MeshState.meshOnline.value
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (online) Icons.Outlined.Bluetooth else Icons.Outlined.BluetoothDisabled, null, tint = if (online) Eo.On else Eo.Danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    val err = MeshState.meshError.value
                    Text(
                        when {
                            err == "bt.off" -> "Bluetooth desligado"
                            err == "ble.nogatt" -> "Bluetooth não iniciou"
                            !online -> "Conectando…"
                            else -> "${e.present().size} por perto"
                        }, color = Eo.Text2, fontSize = 13.sp,
                    )
                }
            }
            IconButton(onClick = { Session.refreshRadar() }) { Icon(Icons.Outlined.Refresh, "Atualizar pessoas por perto", tint = Eo.Text2) }
            if (on) IconButton(onClick = { showFilter = !showFilter }) { Icon(Icons.Outlined.Tune, "Filtros", tint = if (showFilter) Eo.On else Eo.Text2) }
            if (place == null) {
                IconButton(onClick = { scan.launch(ScanOptions().setPrompt("Aponte para o QR do lugar").setBeepEnabled(false).setOrientationLocked(false)) }) { Icon(Icons.Outlined.QrCodeScanner, "Ler QR do lugar", tint = Eo.Text2) }
                IconButton(onClick = { hostOpen = true }) { Icon(Icons.Outlined.Storefront, "Sou o lugar", tint = Eo.Text2) }
            } else IconButton(onClick = { Session.leavePlace() }) { Icon(Icons.Outlined.Close, "Sair do lugar", tint = Eo.Text2) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            if (on) EoGhostButton("ON · Visível no local", { Session.goOff() }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
            else if (Session.offToday()) EoGhostButton("Você saiu do radar hoje · volta às 06:00", { }, Modifier.fillMaxWidth(), enabled = false)
            else EoButton("Ficar ON", { if (Session.canGoOn()) Session.goOn() else needProfile = true }, Modifier.fillMaxWidth())
        }
        if (place != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
            val showOut = e.showOutside
            EoGhostButton(
                if (showOut) "Visível dentro e fora · tocar para só dentro" else "Visível só aqui dentro · tocar para mostrar fora",
                { Session.setShowOutside(!showOut) }, Modifier.fillMaxWidth(),
                icon = if (showOut) Icons.Outlined.Visibility else Icons.Outlined.Lock,
            )
        }
        if (place == null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            EoGhostButton("Escanear QR do local", { scan.launch(ScanOptions().setPrompt("Aponte para o QR do lugar").setBeepEnabled(false).setOrientationLocked(false)) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.QrCodeScanner)
        }
        if (showFilter && on) FilterBar(filter) { filter = it }

        val people = if (on) e.grid(filter) else e.present()
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
            MapView(place, people, !on, if (place == null) e.nearbyPlaces() else emptyList(), onOpen = { open = it.pseudo }, onPlace = { placeDlg = it },
                selfThumb = ProfileStore.thumb(ctx), selfOn = on, onSelf = { Session.goTab = 2 })
            if (!on) Text(
                if (people.isEmpty()) "Radar ligado. Aperte \"Ficar ON\" para aparecer e ver as fotos de quem estiver por perto."
                else "Aperte \"Ficar ON\" para ver as fotos.", color = Eo.Text2, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
            )
            else if (people.isEmpty()) Text("Ninguém por perto ainda. Quem chegar aparece aqui.", color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center).padding(32.dp))
        }
        if (on) {
            val nIn = e.inbox.visible().size + e.intros.pending().size
            val nOut = e.sender.activeCount()
            val ready = e.sender.list().firstOrNull { it.state == OutState.ACEITO }
            if (nIn > 0 || nOut > 0 || e.inbox.accepted != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                if (ready != null) EoButton("${e.peers[ready.acceptedBy.ifEmpty { ready.target }]?.nick ?: "Alguém"} aceitou! Quero conhecer", { e.wantToMeet(ready.id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
                else EoButton(
                    if (nIn > 0) "$nIn recebido(s) · ver agora" else "$nOut interesse(s) aguardando",
                    { Session.goTab = 1 }, Modifier.fillMaxWidth(), icon = Icons.Outlined.FavoriteBorder, friend = e.intros.pending().isNotEmpty(),
                )
            }
        }
    }

    open?.let { id ->
        val p = e.peers[id]
        if (p == null) open = null else PeerSheet(p, filter) { open = null }
    }
    placeDlg?.let { pl ->
        Dialog(onDismissRequest = { placeDlg = null }) {
            EoCard {
                Text(pl.name, color = Eo.On, fontSize = 18.sp)
                Text("Entrar leva você para o grupo do lugar: só quem está nele se vê. Você pode sair quando quiser.", color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoButton("Entrar", { placeDlg = null; joinDlg = pl })
                    EoGhostButton("Ficar de fora", { placeDlg = null })
                }
            }
        }
    }
    joinDlg?.let { pl -> JoinPlaceDialog(pl) { joinDlg = null } }
    if (needProfile) {
        val p = Session.profile
        Dialog(onDismissRequest = { needProfile = false }) {
            EoCard {
                Text("Antes de ficar ON", color = Eo.Text, fontSize = 18.sp)
                Spacer(Modifier.height(6.dp))
                Req("Tenho 18 anos ou mais", p.adult)
                Req("Apelido preenchido", p.nick.isNotBlank())
                Req("Foto de hoje tirada na câmera", Session.photoOk())
                Req("\"Me interesso por\" escolhido", p.interests.isNotEmpty())
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EoButton("Ir ao Perfil", { needProfile = false; Session.goTab = 2 })
                    EoGhostButton("Depois", { needProfile = false })
                }
            }
        }
    }
    if (hostOpen) HostDialog { hostOpen = false }
}

@Composable
private fun Req(t: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
        Icon(if (ok) Icons.Outlined.Check else Icons.Outlined.Close, null, tint = if (ok) Eo.On else Eo.Danger, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(t, color = if (ok) Eo.Text else Eo.Text2, fontSize = 14.sp)
    }
}

@Composable
private fun HostDialog(onClose: () -> Unit) {
    var name by remember { mutableStateOf(Prefs.getString("host_name", "")) }
    var zones by remember { mutableStateOf(Prefs.getString("host_zones", "Entrada, Bar, Pista, Banheiro")) }
    var vid by remember { mutableStateOf(Prefs.getString("host_vid", "")) }
    var code by remember { mutableStateOf(Prefs.getString("host_code", "")) }
    var manager by remember { mutableStateOf(vid.isNotEmpty()) }
    var place by remember { mutableStateOf<Place?>(null) }
    val ctx = LocalContext.current
    var locating by remember { mutableStateOf(false) }
    fun create() {
        Prefs.putString("host_name", name); Prefs.putString("host_zones", zones)
        val v = vid.trim().lowercase().takeIf { manager && it.matches(Regex("[0-9a-f]{12}")) } ?: ""
        Prefs.putString("host_vid", v); Prefs.putString("host_code", if (v.isEmpty()) "" else code.trim())
        val z = zones.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(10)
        locating = true
        Places.locate(ctx) { l ->
            locating = false
            place = Place(PlaceCode.newKey(), name.ifBlank { "Meu lugar" }, z, ProfileStore.today(), l?.first ?: Double.NaN, l?.second ?: Double.NaN,
                Prefs.getString("host_vid", ""))
        }
    }
    val locPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { create() }
    Dialog(onDismissRequest = onClose) {
        EoCard {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Sou o lugar", color = Eo.Text, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                val pl = place
                if (pl == null) {
                    OutlinedTextField(name, { name = it.take(40) }, label = { Text("Nome do lugar") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(zones, { zones = it.take(160) }, label = { Text("Pontos, separados por vírgula") }, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { manager = !manager }) {
                        androidx.compose.material3.Checkbox(manager, { manager = it })
                        Text("Sou o gerente de uma casa credenciada", color = Eo.Text, fontSize = 14.sp)
                    }
                    if (manager) {
                        OutlinedTextField(vid, { vid = it.take(12) }, label = { Text("Código do lugar") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(code, { code = it.take(40) }, label = { Text("Código do gerente") }, singleLine = true, colors = eoFieldColors(), modifier = Modifier.fillMaxWidth())
                        Text("Com os códigos, o QR de toda noite usa o mesmo lugar do mapa, e o painel do gerente mostra o movimento.", color = Eo.Text2, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Faça isso estando no lugar: o GPS do seu celular marca o ponto no mapa.", color = Eo.Text2, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    EoButton(if (locating) "Pegando a localização…" else "Criar lugar da noite", {
                        if (Places.hasPerm(ctx)) create() else locPerm.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                    }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !locating)
                } else {
                    val bmp = remember(pl) { QrUtils.make(PlaceCode.encode(pl)) }
                    val live = Session.engine?.hosting == pl
                    Text(pl.name, color = Eo.On, fontSize = 16.sp)
                    if (!pl.hasGps) Text("Sem localização: o lugar não aparece no mapa. Ligue o GPS e gere outro.", color = Eo.Danger, fontSize = 12.sp)
                    androidx.compose.foundation.Image(bmp.asImageBitmap(), "QR do lugar", Modifier.fillMaxWidth().padding(8.dp))
                    Text("O QR vale só nesta noite. Quem estiver perto também vê o lugar no radar como um ponto maior.", color = Eo.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    if (live) EoGhostButton("Parar de aparecer no radar", { Session.host(null) }, Modifier.fillMaxWidth())
                    else EoButton("Aparecer no radar", { Session.host(pl) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Storefront)
                    Spacer(Modifier.height(8.dp))
                    EoGhostButton("Gerar outro", { Session.host(null); place = null }, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                EoGhostButton("Fechar", onClose, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun FilterBar(f: GridFilter, onChange: (GridFilter) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        ChipGroup(Gender.entries, f.genders, { it.label }, { x -> onChange(f.copy(genders = f.genders.toggle(x))) })
        ChipGroup(AgeBand.entries, f.ages, { it.label }, { x -> onChange(f.copy(ages = f.ages.toggle(x))) })
        ChipGroup(Intent.entries, f.intents, { it.label }, { x -> onChange(f.copy(intents = f.intents.toggle(x))) })
    }
}

private fun <T> Set<T>.toggle(x: T): Set<T> = if (x in this) this - x else this + x

/** O radar como um "mapa" vivo: bolhas flutuando devagar sem ordem; lugares aparecem como pontos maiores na lateral. */
@Composable
private fun MapView(
    place: Place?, people: List<Peer>, anonymous: Boolean, places: List<Place>,
    onOpen: (Peer) -> Unit, onPlace: (Place) -> Unit,
    selfThumb: ByteArray?, selfOn: Boolean, onSelf: () -> Unit,
) {
    val zones = place?.withZonesOrDefault() ?: emptyList()
    val t = rememberInfiniteTransition(label = "drift")
    val a by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Restart), label = "a")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(Eo.Bg).border(BorderStroke(1.dp, Eo.Border), RoundedCornerShape(28.dp))) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            // mapa discreto de fundo, centrado em mim; lugares por perto viram pontinhos sem nome (quem está lá dentro)
            Tiles.rev.let { }
            Places.loc?.let { (la, lo) -> drawRadarMap(la, lo, Places.nearby) }
            val step = 22.dp.toPx()
            var gx = step / 2
            while (gx < size.width) {
                var gy = step / 2
                while (gy < size.height) { drawCircle(Eo.Border, 1.4.dp.toPx(), androidx.compose.ui.geometry.Offset(gx, gy)); gy += step }
                gx += step
            }
            val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height - 84.dp.toPx())
            for (k in 0..2) {
                val f = (pulse + k / 3f) % 1f
                drawCircle(Eo.On.copy(alpha = (1f - f) * 0.28f), radius = f * size.maxDimension * 0.85f, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
        val side = if (places.isEmpty()) 0.dp else 92.dp
        val w = maxWidth - side; val h = maxHeight
        zones.forEachIndexed { i, z ->
            val frac = (i + 0.5f) / zones.size
            Text(z, color = Eo.Text2, fontSize = 11.sp, modifier = Modifier.offset(x = (w - 80.dp) * frac, y = if (i % 2 == 0) 6.dp else h - 24.dp))
        }
        // lugares: pontos maiores de lado
        places.forEachIndexed { i, pl ->
            Column(
                Modifier.offset(x = w + 8.dp, y = 16.dp + 96.dp * i).width(76.dp).clickable { onPlace(pl) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(Eo.Card).border(BorderStroke(3.dp, Eo.On), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Storefront, pl.name, tint = Eo.On, modifier = Modifier.size(30.dp)) }
                Text(pl.name, color = Eo.Text, fontSize = 11.sp, maxLines = 1)
            }
        }
        // eu mesmo: sempre visível no radar (borda branca); sem ON ainda, só um contorno
        Column(
            Modifier.offset(x = w / 2 - 34.dp + (sin(a) * 6).dp, y = h - 112.dp + (cos(a) * 6).dp).width(68.dp).clickable { onSelf() },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (selfThumb != null && selfThumb.isNotEmpty()) Avatar(selfThumb, "Eu", 56.dp, ring = Eo.Text)
            else Box(Modifier.size(56.dp).clip(CircleShape).background(Eo.Card).border(BorderStroke(2.dp, Eo.Text), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Person, "Eu", tint = Eo.Text2, modifier = Modifier.size(28.dp))
            }
            Text(if (selfOn) "Você" else "Você · oculto", color = Eo.Text, fontSize = 11.sp, maxLines = 1)
        }
        val n = people.size.coerceAtLeast(1)
        val cols = kotlin.math.ceil(kotlin.math.sqrt(n * (w.value / h.value))).toInt().coerceAtLeast(1)
        val rows = kotlin.math.ceil(n / cols.toFloat()).toInt().coerceAtLeast(1)
        val cw = w / cols; val ch = (h - 130.dp).coerceAtLeast(60.dp) / rows
        val size = (if (anonymous) 18.dp else minOf(64.dp, cw * 0.8f, ch * 0.8f).coerceAtLeast(36.dp))
        people.sortedBy { it.pseudo }.forEachIndexed { i, p ->
            val hsh = p.pseudo.hashCode()
            val jx = (((hsh shr 3) and 0xff) / 255f - 0.5f) * 0.4f
            val jy = (((hsh shr 11) and 0xff) / 255f - 0.5f) * 0.4f
            val ph = ((hsh shr 19) and 0xff) / 255f * 6.28f
            val cx = cw * ((i % cols) + 0.5f + jx) - size / 2
            val cy = 24.dp + ch * ((i / cols) + 0.5f + jy) - size / 2
            val dx = (sin(a + ph) * 10).dp; val dy = (cos(a + ph) * 10).dp
            if (anonymous) {
                Box(Modifier.offset(x = cx + dx, y = cy + dy).size(size).clip(CircleShape).background(Eo.On.copy(alpha = 0.55f)))
            } else {
                val couple = p.coupleId.isNotEmpty()
                val e = Session.engine
                val inside = e != null && (e.isInside(p) || p.inside)
                Column(Modifier.offset(x = cx + dx, y = cy + dy).clickable { onOpen(p) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(p.thumb, p.nick.ifBlank { "?" }, size, ring = if (couple) Eo.Text else Eo.On)
                    if (inside) Text("dentro", color = Eo.Bg, fontSize = 9.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Eo.On).padding(horizontal = 5.dp))
                    else if (e?.inPlace == true) Text("fora", color = Eo.Text, fontSize = 9.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Eo.Elev).padding(horizontal = 5.dp))
                }
            }
        }
    }
}

// ===================================================================== painel de baixo

@Composable
fun InboxContent(full: Boolean) {
    val e = Session.engine ?: return
    val ctx = LocalContext.current
    var view by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis()
    val incoming = e.inbox.visible()
    val outs = e.sender.list().filter { it.state == OutState.ENVIADO || it.state == OutState.ACEITO }
    val intros = e.intros.pending()
    val accepted = e.inbox.accepted
    val expired = now - e.expiredNotice < 6_000L
    val coupleMsg = e.coupleNotice?.takeIf { now - it.second < 8_000L }?.first
    if (incoming.isEmpty() && outs.isEmpty() && intros.isEmpty() && accepted == null && !expired && coupleMsg == null) {
        if (full) Text("Nada por aqui ainda. Quando alguém se interessar por você, o cartão aparece aqui.", color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
        return
    }
    Column(
        Modifier.fillMaxWidth().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (coupleMsg != null) Text(coupleMsg, color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
        if (expired) Text(Fichas.EXPIRADO, color = Eo.Text2, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
        if (accepted != null) EoCard(elevated = true) {
            val p = e.peers[accepted.from]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(p?.thumb, p?.nick ?: "?", 48.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Você aceitou ${p?.nick ?: ""}!", color = Eo.On, fontSize = 15.sp)
                    Text("O encontro abre direto para os dois.", color = Eo.Text2, fontSize = 13.sp)
                }
            }
        }
        for (i in intros) {
            val b = e.peers[i.friend]; val t = e.peers[i.target]
            EoCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(t?.thumb, t?.nick ?: "?", 52.dp, Eo.Friend)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("${b?.nick ?: "Um amigo"} quer te apresentar a ${t?.nick ?: "alguém"}", color = Eo.Text, fontSize = 14.sp)
                        Text(Fichas.apresentacao.getOrElse(i.ficha) { "" }, color = Eo.Friend, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EoButton("Autorizar", { e.authorizeIntro(i.id, 10) }, friend = true, icon = Icons.Outlined.PersonAdd)
                    EoGhostButton("Dispensar", { e.intros.decline(i.id); Session.tick++ })
                }
            }
        }
        for (inc in incoming) {
            val p = e.peers[inc.from]
            val left = inc.waitMs - Rules.RECEIVER_MARGIN_MS - (now - inc.receivedAt)
            EoCard(elevated = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clickable { view = inc.id }) { Avatar(p?.thumb, p?.nick ?: "?", 64.dp, if (inc.viaFriend != null) Eo.Friend else Eo.On) }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${p?.nick ?: "Alguém"} · ${p?.card?.age?.label ?: ""}", color = Eo.Text, fontSize = 15.sp)
                        Text("${p?.card?.intent?.label ?: ""} · ${fmt(left)}", color = Eo.Text2, fontSize = 13.sp)
                        if (e.me.coupleId.isNotEmpty()) Text(
                            if (inc.mode == Couple.BOTH) "Interesse no casal · vale o que for primeiro: quem responder decide pelos dois." else "Interesse só em você.",
                            color = Eo.Text2, fontSize = 12.sp,
                        )
                        if (inc.viaFriend != null) {
                            val fr = e.peers[inc.viaFriend]?.nick ?: "Um amigo"
                            Text("Esquema de $fr: ${Fichas.apresentacao.getOrElse(inc.introFicha) { "" }}", color = Eo.Friend, fontSize = 13.sp)
                        }
                    }
                    IconButton(onClick = { e.inbox.block(inc.from); Session.tick++ }) { Icon(Icons.Outlined.Block, "Bloquear", tint = Eo.Text2) }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EoButton("Quero conhecer", { accept(ctx, inc.id) }, icon = Icons.Outlined.Check)
                    EoGhostButton("Ver perfil", { view = inc.id })
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    EoGhostButton("Descartar", { e.decline(inc.id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Close)
                }
            }
        }
        for (o in outs) {
            val p = e.peers[o.target]
            EoCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p?.thumb, p?.nick ?: "?", 44.dp, if (o.viaFriend != null) Eo.Friend else Eo.On)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        if (o.state == OutState.ACEITO) {
                            Text("${p?.nick ?: "A pessoa"} aceitou!", color = Eo.On, fontSize = 15.sp)
                            Text("Toque em Quero conhecer · ${fmt(Rules.ACCEPT_TAP_MS - (now - o.acceptedAt))}", color = Eo.Text2, fontSize = 13.sp)
                        } else {
                            Text("Interesse em ${p?.nick ?: "alguém"}", color = Eo.Text, fontSize = 15.sp)
                            Text("Aguardando · ${fmt(o.waitMs - (now - o.sentAt))}", color = Eo.Text2, fontSize = 13.sp)
                        }
                    }
                }
                if (o.state == OutState.ACEITO) {
                    Spacer(Modifier.height(8.dp))
                    EoButton("Quero conhecer", { e.wantToMeet(o.id) }, icon = Icons.Outlined.Check)
                } else {
                    Spacer(Modifier.height(6.dp))
                    ChipGroup(Rules.WAITS_MIN, setOf((o.waitMs / 60_000L).toInt()), { "$it min" }, { m -> e.changeWait(o.id, m); Session.tick++ })
                    Spacer(Modifier.height(6.dp))
                    EoGhostButton("Excluir (some do radar hoje)", { e.cancelInterest(o.id); Session.tick++ }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Close)
                }
            }
        }
    }
    view?.let { id ->
        val inc = incoming.firstOrNull { it.id == id }
        val p = inc?.let { e.peers[it.from] }
        if (inc == null || p == null) view = null else Dialog(onDismissRequest = { view = null }) {
            EoCard(elevated = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PeerProfile(p)
                    Spacer(Modifier.height(12.dp))
                    EoButton("Quero conhecer", { view = null; accept(ctx, id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
                    Spacer(Modifier.height(6.dp))
                    EoGhostButton("Descartar", { view = null; e.decline(id) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Close)
                    EoGhostButton("Fechar", { view = null }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

private fun accept(ctx: android.content.Context, id: String) {
    val ok = Session.engine?.accept(id) == true
    Toast.makeText(ctx, if (ok) "Aceito! Aguardando a outra pessoa confirmar." else "Esse interesse não está mais disponível.", Toast.LENGTH_SHORT).show()
}

// ===================================================================== bolha ampliada

@Composable
private fun PeerSheet(peer: Peer, filter: GridFilter, onClose: () -> Unit) {
    val e = Session.engine ?: return
    val ctx = LocalContext.current
    Session.tick.let { }
    val group = e.members(peer)
    var wait by remember { mutableStateOf(10) }
    var mode by remember { mutableStateOf(Prefs.getInt(Prefs.COUPLE_MODE, Couple.BOTH)) }
    var friendStep by remember { mutableStateOf(0) }      // 0 = nada, 1 = escolher amigo, 2 = escolher ficha
    var friend by remember { mutableStateOf<Peer?>(null) }

    Dialog(onDismissRequest = onClose) {
        EoCard(elevated = true) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (friendStep) {
                    1 -> {
                        Text("Quem é seu amigo solteiro aqui?", color = Eo.Friend, fontSize = 17.sp)
                        Text("Ele(a) precisa autorizar antes de qualquer coisa ser enviada.", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                        e.present().filter { it.pseudo != peer.pseudo && it.coupleId.isEmpty() }.forEach { f ->
                            Row(Modifier.fillMaxWidth().clickable { friend = f; friendStep = 2 }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(f.thumb, f.nick.ifBlank { "?" }, 44.dp, Eo.Friend); Spacer(Modifier.width(10.dp))
                                Text(f.nick.ifBlank { "Sem apelido" }, color = Eo.Text, fontSize = 15.sp)
                            }
                        }
                        EoGhostButton("Voltar", { friendStep = 0 }, Modifier.fillMaxWidth())
                    }
                    2 -> {
                        Text("Como você apresenta ${friend?.nick ?: "seu amigo"}?", color = Eo.Friend, fontSize = 17.sp)
                        Spacer(Modifier.height(8.dp))
                        Fichas.apresentacao.forEachIndexed { i, t ->
                            EoGhostButton(t, {
                                friend?.let { f -> e.proposeIntro(f, peer, i); Toast.makeText(ctx, "Pedido enviado. Ele(a) decide.", Toast.LENGTH_SHORT).show() }
                                friendStep = 0; onClose()
                            }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
                        }
                        EoGhostButton("Voltar", { friendStep = 1 }, Modifier.fillMaxWidth())
                    }
                    else -> {
                        group.forEach { m ->
                            PeerProfile(m)
                            Spacer(Modifier.height(12.dp))
                        }
                        if (group.size > 1) {
                            Text("CASAL", color = Eo.Bg, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Eo.Text).padding(horizontal = 8.dp, vertical = 2.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("Casal: gostar de casal define quem aparece. Aqui você escolhe com quem é o interesse. Qualquer um dos dois pode responder primeiro.", color = Eo.Text2, fontSize = 13.sp)
                            Spacer(Modifier.height(6.dp))
                            ChipGroup(Couple.options(group.map { it.card.gender }), setOf(mode.takeIf { it in Couple.options(group.map { g -> g.card.gender }) } ?: Couple.BOTH), { Couple.label(it) }, { mode = it })
                        }
                        Text("Esperar resposta por:", color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        ChipGroup(Rules.WAITS_MIN, setOf(wait), { "$it min" }, { wait = it })
                        Spacer(Modifier.height(10.dp))
                        val reach = e.canReach(peer)
                        val can = e.sender.canSend() && reach
                        if (!reach) Text("Você está visível só dentro do lugar. Para chamar quem está fora, mostre-se também para fora no topo do radar.", color = Eo.Friend, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
                        Text("Ativos: ${e.sender.activeCount()} de ${Rules.MAX_ACTIVE} · Hoje: ${e.sender.sentTonight} de ${Rules.MAX_PER_NIGHT}", color = Eo.Text2, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        EoButton("Marcar interesse", {
                            if (e.sendInterest(peer, wait, mode = if (group.size > 1 && mode in Couple.options(group.map { it.card.gender })) mode else Couple.BOTH)) { Toast.makeText(ctx, "Interesse enviado.", Toast.LENGTH_SHORT).show(); onClose() }
                            else Toast.makeText(ctx, "Não foi possível agora.", Toast.LENGTH_SHORT).show()
                        }, Modifier.fillMaxWidth(), icon = Icons.Outlined.FavoriteBorder, enabled = can)
                        if (!can && reach) Text(
                            when {
                                e.role != null -> "Você está num encontro."
                                e.sender.sentTonight >= Rules.MAX_PER_NIGHT -> "Você usou todos os interesses de hoje."
                                else -> "Você já tem ${Rules.MAX_ACTIVE} interesses ativos. Espere um expirar."
                            }, color = Eo.Text2, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        EoButton("Esquema de amigo", { friendStep = 1 }, Modifier.fillMaxWidth(), icon = Icons.Outlined.PersonAdd, friend = true)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EoGhostButton("Bloquear", { e.inbox.block(peer.pseudo); onClose() }, icon = Icons.Outlined.Block)
                            EoGhostButton("Fechar", onClose)
                        }
                    }
                }
            }
        }
    }
}


/** Zoom do mapa de fundo do radar: perto o bastante para ver a quadra (cerca de 400 m de largura na tela). */
private const val RADAR_ZOOM = 17

/** Desenha o mapa da cidade bem apagado, centrado em mim, e os lugares por perto como pontinhos sem nome. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRadarMap(lat: Double, lng: Double, places: List<NearPlace>) {
    val z = RADAR_ZOOM
    val tilePx = 256.0 * density
    val wx = Geo.worldX(lng, z.toDouble()) / 256.0; val wy = Geo.worldY(lat, z.toDouble()) / 256.0     // em blocos
    val cx = size.width / 2.0; val cy = size.height - 84.0 * density                                   // "você" fica embaixo, no meio
    val max = (1 shl z) - 1
    val x0 = kotlin.math.floor(wx - cx / tilePx).toInt(); val x1 = kotlin.math.floor(wx + (size.width - cx) / tilePx).toInt()
    val y0 = kotlin.math.floor(wy - cy / tilePx).toInt(); val y1 = kotlin.math.floor(wy + (size.height - cy) / tilePx).toInt()
    for (tx in x0..x1) for (ty in y0..y1) {
        if (ty < 0 || ty > max) continue
        val img = Tiles.get(z, ((tx % (max + 1)) + max + 1) % (max + 1), ty) ?: continue
        drawImage(
            img, androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(img.width, img.height),
            androidx.compose.ui.unit.IntOffset((cx + (tx - wx) * tilePx).toInt(), (cy + (ty - wy) * tilePx).toInt()),
            androidx.compose.ui.unit.IntSize(tilePx.toInt() + 1, tilePx.toInt() + 1), alpha = 0.22f, colorFilter = darkMap,
        )
    }
    // lugares: só a quantidade, como pontinhos em volta do centro do lugar; nunca quem é
    val near = places.filter { Geo.km(lat, lng, it.lat, it.lng) < 0.6 }
    for (p in near) {
        val px = (cx + (Geo.worldX(p.lng, z.toDouble()) / 256.0 - wx) * tilePx).toFloat()
        val py = (cy + (Geo.worldY(p.lat, z.toDouble()) / 256.0 - wy) * tilePx).toFloat()
        val n = p.dots.coerceAtMost(24)
        val step = 7f * density
        Geo.ring(n).forEach { (dx, dy) ->
            drawCircle(Eo.Text2.copy(alpha = 0.55f), 2.6f * density, androidx.compose.ui.geometry.Offset(px + (dx * step).toFloat(), py + (dy * step).toFloat()))
        }
        if (p.going > 0) drawCircle(Eo.Friend.copy(alpha = 0.5f), (kotlin.math.sqrt(n.toDouble()) * step + 10 * density).toFloat(),
            androidx.compose.ui.geometry.Offset(px, py), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * density))
    }
}

/** Entrar num lugar: escolher se aparece só para quem está dentro ou também para quem está fora. */
@Composable
fun JoinPlaceDialog(pl: Place, onClose: () -> Unit) {
    run {
        Dialog(onDismissRequest = onClose) {
            EoCard {
                Text("Entrar em ${pl.name.ifBlank { "lugar" }}", color = Eo.On, fontSize = 18.sp)
                Spacer(Modifier.height(6.dp))
                Text("Como você quer aparecer? Dá para mudar depois, no topo do radar.", color = Eo.Text2, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                EoButton("Só para quem está aqui dentro", { onClose(); Session.joinPlace(pl, false) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Lock)
                Text("Quem está do lado de fora não vê sua foto: no mapa você é só um ponto sem nome. Você vê quem está dentro e fora, mas só chama quem está dentro.", color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                EoGhostButton("Também para quem está do lado de fora", { onClose(); Session.joinPlace(pl, true) }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Visibility)
                Text("Quem está fora vê sua foto, com a marca de que você está dentro, e pode te chamar.", color = Eo.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                EoGhostButton("Cancelar", onClose, Modifier.fillMaxWidth())
            }
        }
    }
}
