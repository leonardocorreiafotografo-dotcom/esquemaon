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
    fun canGoOn() = Gate.canEnter(if (photoOk()) ProfileStore.today() else -1, ProfileStore.today(), profile.interests, profile.adult) && profile.nick.isNotBlank()

    private fun newPseudo() = ByteArray(4).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun makeEngine(): Engine {
        val pr = profile
        val me = Me(newPseudo(), Kind.INDIVIDUAL, Gender.OUTRO, AgeBand.A18_25, Intent.CONVERSAR, "", emptySet(), ByteArray(0), emptyList())
        val e = Engine(me, E2E.newKeyPair(), Clock { System.currentTimeMillis() }, MeshHub)
        e.onChange = { tick++; checkIncoming() }
        if (on) fillMe(e, pr)
        return e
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
        e.visible = true
    }

    /** Abre o radar (escutando). Chamado quando as permissões do Bluetooth estão ok. */
    fun startRadar() {
        if (started) return
        val e = makeEngine()
        engine = e; started = true
        MeshService.start(app)
        MeshHub.start(app, Mesh.RADAR_KEY, e)
    }

    fun goOn(): Boolean {
        if (!started || !canGoOn()) return false
        on = true
        engine?.let { fillMe(it, profile); it.sendPresence() }
        tick++
        return true
    }

    fun goOff() {
        on = false
        swapEngine(place)           // novo apelido interno: some do radar
    }

    private fun swapEngine(p: Place?) {
        val e = makeEngine()
        e.visible = on
        engine?.hosting?.let { e.hosting = it }
        engine = e
        MeshHub.swap(p?.key ?: Mesh.RADAR_KEY, e)
        lastIncoming = 0; tick++
    }

    fun joinPlace(p: Place) {
        if (!started) return
        place = p
        swapEngine(p)
    }

    fun leavePlace() { place = null; swapEngine(null) }

    /** A casa anuncia o lugar no radar (aparece como ponto maior para quem está perto). */
    fun host(p: Place?) { engine?.hosting = p; engine?.sendPresence(); tick++ }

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
