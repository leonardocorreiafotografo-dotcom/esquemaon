package com.esquemaon

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.esquemaon.core.*
import com.esquemaon.mesh.E2E
import com.esquemaon.mesh.Engine
import com.esquemaon.mesh.Me
import com.esquemaon.mesh.Mesh
import com.esquemaon.mesh.MeshHub
import java.security.SecureRandom

/**
 * Estado do app. O radar abre ligado, só escutando (pontos sem foto). Depois do cadastro e do botão ON a pessoa
 * passa a aparecer com foto. O lugar é opcional: um ponto maior no radar; entrar troca para o grupo fechado dele.
 */
object Session {
    lateinit var app: Context
    var profile by mutableStateOf(Profile())
    var place by mutableStateOf<Place?>(null)
    var started by mutableStateOf(false)
    var on by mutableStateOf(false)
    var goTab by mutableIntStateOf(-1)
    var engine: Engine? = null
    var tick by mutableIntStateOf(0)
    private var lastIncoming = 0

    fun init(c: Context) { app = c.applicationContext; profile = ProfileStore.load() }

    fun save() { ProfileStore.save(profile) }
    fun photoOk() = ProfileStore.photoOk(app, profile)

    /** Só liga com 18+, apelido, foto do dia e "me interesso por" preenchido. */
    /** "Não deu certo": quem passou por isso fica fora do radar até as 06:00. */
    fun offToday() = Prefs.getLong("off_day", -1) == ProfileStore.today()
    fun blockToday() { Prefs.putLong("off_day", ProfileStore.today()); goOff() }
    /** Libera o radar de novo antes das 06:00 (útil nos testes). */
    fun clearBlock() { Prefs.putLong("off_day", -1); tick++ }
    @Volatile var foreground = false

    /** Quem pode me ver. -1 = ainda não escolheu (a tela "Quem pode te ver?" aparece antes do primeiro ON). */
    var visMode: Int
        get() {
            val v = Prefs.getInt("vis2", -2)
            if (v != -2) return v
            val old = Prefs.getInt("vis_mode", -1)                          // versões 0.11/0.12: só "todo mundo perto" vira Visível
            return if (old < 0) -1 else if (old == 2) Vis.VISIVEL.code else Vis.PONTO.code
        }
        set(v) { Prefs.putInt("vis2", v); engine?.visMode = if (v < 0) Vis.PONTO.code else v; engine?.sendPresence(); tick++ }
    val visChosen get() = visMode >= 0
    val vis get() = Vis.of(visMode) ?: Vis.PONTO
    /** Alcance de visão fora de um lugar: 50 m (padrão) ou 100 m (limite). */
    var viewR: Int
        get() = Prefs.getInt("view_r", Vis.R_DEF).coerceIn(Vis.R_MIN, Vis.R_MAX)
        set(v) { Prefs.putInt("view_r", v.coerceIn(Vis.R_MIN, Vis.R_MAX)); engine?.viewR = viewR; engine?.sendPresence(); tick++ }

    fun canGoOn() = !offToday() && Gate.canEnter(if (photoOk()) ProfileStore.today() else -1, ProfileStore.today(), profile.interests, profile.adult) && profile.nick.isNotBlank()

    /** Apelido interno e chaves fixos durante a noite (mesmo reabrindo o app): sem bolinhas fantasmas. */
    private fun nightIdentity(): Triple<String, java.security.KeyPair, String> {
        val day = ProfileStore.today()
        var install = Prefs.getString("install", "")
        if (install.isEmpty()) { install = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }; Prefs.putString("install", install) }
        // marca do aparelho: usa o ANDROID_ID (sobrevive a desinstalar e instalar de novo) misturado com o dia
        val aid = try { android.provider.Settings.Secure.getString(app.contentResolver, android.provider.Settings.Secure.ANDROID_ID) } catch (_: Exception) { null }
        val dv = java.security.MessageDigest.getInstance("SHA-256").digest("EODV|${if (aid.isNullOrBlank()) install else aid}|$day".toByteArray()).take(6).joinToString("") { "%02x".format(it) }
        if (Prefs.getLong("night_day", -1) == day) {
            val pub = E2E.pubFromString(Prefs.getString("night_pub", ""))
            val priv = E2E.privFromBytes(java.util.Base64.getDecoder().decode(Prefs.getString("night_priv", "")))
            val ps = Prefs.getString("night_pseudo", "")
            if (pub != null && priv != null && ps.isNotEmpty()) return Triple(ps, java.security.KeyPair(pub, priv), dv)
        }
        val kp = E2E.newKeyPair()
        val ps = ByteArray(4).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        Prefs.putLong("night_day", day); Prefs.putString("night_pseudo", ps)
        Prefs.putString("night_pub", E2E.pubToString(kp.public))
        Prefs.putString("night_priv", java.util.Base64.getEncoder().encodeToString(E2E.privToBytes(kp.private)))
        return Triple(ps, kp, dv)
    }

    private fun fillMe(e: Engine, pr: Profile) {
        val m = e.me
        m.kind = if (pr.isCouple) Kind.CASAL else Kind.INDIVIDUAL
        m.gender = pr.gender; m.age = pr.age; m.intent = pr.intent
        m.phrase = pr.phrase.ifBlank { pr.nick }; m.nick = pr.nick
        m.interests = pr.interests; m.clothing = pr.clothing
        m.thumb = ProfileStore.thumb(app) ?: ByteArray(0); m.photos = ProfileStore.photos(app)
        m.coupleId = if (pr.isCouple) CoupleCode.nightly(pr.coupleId, ProfileStore.today()) else ""
        m.member = pr.member
    }

    /** Abre o radar (escutando). Chamado quando as permissões do Bluetooth estão ok. */
    fun startRadar() {
        if (started) return
        val (ps, kp, dv) = nightIdentity()
        val me = Me(ps, Kind.INDIVIDUAL, Gender.OUTRO, AgeBand.A18_25, Intent.CONVERSAR, "", emptySet(), ByteArray(0), emptyList(), dv = dv)
        val e = Engine(me, kp, Clock { System.currentTimeMillis() }, SimWire)
        e.onChange = { tick++; checkIncoming() }
        val day = ProfileStore.today()
        if (Prefs.getLong("hidden_day", -1) == day) e.hidden.addAll(Prefs.getString("hidden_list", "").split(",").filter { it.isNotEmpty() })
        if (Prefs.getLong("hidden_day", -1) == day) e.hiddenDv.addAll(Prefs.getString("hidden_dv", "").split(",").filter { it.isNotEmpty() })
        e.onHide = { Prefs.putLong("hidden_day", day); Prefs.putString("hidden_list", e.hidden.joinToString(",")); Prefs.putString("hidden_dv", e.hiddenDv.joinToString(",")) }
        e.onEvent = { k ->
            if (k == "done") { goOff(); say("Esquema feito! Você voltou invisível (radar OFF). Quando quiser, aperte Ficar ON de novo.") }
            else if (k == "nok") { android.widget.Toast.makeText(app, "Encontro encerrado. Vocês não se veem mais esta noite; o radar segue com os outros.", android.widget.Toast.LENGTH_LONG).show(); refreshRadar() }
            else { Notify.show(app, k); if (k == "go") goTab = 0 }
        }
        e.blur = { Places.blurred() }
        engine = e; started = true
        if (Places.sim) SimBots.start()
        MeshService.start(app)
        MeshHub.start(app, place?.key, e)
        e.visMode = vis.code; e.viewR = viewR; e.myPos = { Places.loc }
        place?.let { e.enterPlace(Prefs.getBool("show_outside", false) && vis == Vis.VISIVEL) }
    }

    fun goOn(): Boolean {
        if (!started || !canGoOn()) return false
        val e = engine ?: return false
        fillMe(e, profile); e.visMode = vis.code; e.viewR = viewR; e.visible = true; on = true
        e.sendPresence(); tick++
        Places.beat()
        return true
    }

    /** Some do radar dos outros (para de anunciar). Os interesses em andamento continuam. */
    fun goOff() { Places.leave(); on = false; engine?.visible = false; tick++ }

    /** Depois de mudar o perfil com ON ligado, atualiza o que os outros veem. */
    fun refreshMe() { val e = engine ?: return; if (on) { fillMe(e, profile); e.sendPresence() } }

    /** Atualiza as pessoas por perto sem sair do radar nem mexer no ON/OFF. */
    fun refreshRadar() { val e = engine ?: return; MeshHub.refreshRadar(); e.refreshPeers(); tick++ }

    /** Entrar no lugar. [showOutside]: também aparecer para quem está do lado de fora (falso = só quem está dentro vê). */
    fun joinPlace(p: Place, showOutside: Boolean) {
        val e = engine ?: return
        Prefs.putBool("show_outside", showOutside)
        val fora = showOutside && vis == Vis.VISIVEL
        place = p; MeshHub.setPlace(p.key); e.visMode = vis.code; e.enterPlace(fora); tick++
        say("Você entrou em ${p.name.ifBlank { "lugar" }}. " + when {
            fora -> "Quem está fora também vê sua foto."
            else -> "Dentro todos se veem. Quem está fora vê você só como um ponto."
        })
        if (on) Places.beat()
    }

    /** Aviso curto na tela: toda ação mostra o que aconteceu. */
    fun say(msg: String) { android.widget.Toast.makeText(app, msg, android.widget.Toast.LENGTH_LONG).show() }

    /** Foto oculta dentro do lugar: ninguém me vê com foto, e eu também não vejo fotos nem abro perfis. */
    fun setPhotoHidden(hide: Boolean) {
        engine?.setPhotoHidden(hide); tick++
        say(if (hide) "Foto oculta para todos. Você também não vê fotos nem abre perfis enquanto estiver oculto." else "Foto visível de novo: quem pode te ver volta a ver sua foto.")
    }

    fun setShowOutside(show: Boolean) {
        val s = show && vis == Vis.VISIVEL
        Prefs.putBool("show_outside", s); engine?.setShowOutside(s); tick++
        if (show && !s) { say("Para aparecer com foto a quem está fora, mude \"Como você aparece\" para \"Visível\" em Ajustes."); return }
        say(if (s) "Agora quem está do lado de fora também vê sua foto." else "Agora quem está fora vê você só como ponto.")
    }

    fun leavePlace() {
        val e = engine ?: return
        Places.leave()
        val nome = place?.name?.ifBlank { "lugar" }
        place = null; MeshHub.setPlace(null); e.leavePlace(); tick++
        say("Você saiu de ${nome ?: "lugar"}.")
    }

    /** A casa anuncia o lugar no radar (aparece como ponto maior para quem está perto). */
    fun host(p: Place?) { engine?.hosting = p; engine?.sendPresence(); tick++; if (p != null) Places.register(p) }

    fun stopAll() {
        MeshHub.stop(); MeshService.stop(app)
        engine = null; place = null; started = false; on = false; tick++
    }

    private fun checkIncoming() {
        val n = engine?.inbox?.visible()?.size ?: 0
        if (n > lastIncoming && Prefs.getBool(Prefs.VIBRATE, true)) buzz()
        lastIncoming = n
    }

    @Suppress("DEPRECATION")
    private fun buzz() {
        val v = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(180)
    }
}
