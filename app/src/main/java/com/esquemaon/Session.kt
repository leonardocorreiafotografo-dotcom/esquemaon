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
import com.esquemaon.mesh.Engine
import com.esquemaon.mesh.E2E
import com.esquemaon.mesh.MeshHub
import com.esquemaon.mesh.Me
import java.security.SecureRandom

/** Estado da noite: perfil, lugar e motor. A interface observa `tick`. */
object Session {
    lateinit var app: Context
    var profile by mutableStateOf(Profile())
    var place by mutableStateOf<Place?>(null)
    var engine: Engine? = null
    var tick by mutableIntStateOf(0)
    private var lastIncoming = 0

    fun init(c: Context) { app = c.applicationContext; profile = ProfileStore.load() }

    fun save() { ProfileStore.save(profile) }

    fun photoOk() = ProfileStore.photoOk(app, profile)

    /** Só entra com 18+, foto do dia e "me interesso por" preenchido. */
    fun canEnter() = Gate.canEnter(if (photoOk()) ProfileStore.today() else -1, ProfileStore.today(), profile.interests, profile.adult) && profile.nick.isNotBlank()

    fun enter(p: Place): Boolean {
        if (!canEnter()) return false
        val pr = profile
        val pseudo = ByteArray(4).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val thumb = ProfileStore.thumb(app) ?: return false
        val me = Me(
            pseudo, if (pr.isCouple) Kind.CASAL else Kind.INDIVIDUAL, pr.gender, pr.age, pr.intent, pr.phrase.ifBlank { pr.nick },
            pr.interests, thumb, ProfileStore.photos(app),
            if (pr.isCouple) CoupleCode.nightly(pr.coupleId, p.day) else "", pr.member, pr.clothing, pr.nick,
        )
        val e = Engine(me, E2E.newKeyPair(), Clock { System.currentTimeMillis() }, MeshHub)
        e.onChange = { tick++; checkIncoming() }
        engine = e; place = p; lastIncoming = 0
        MeshService.start(app)
        MeshHub.start(app, p, e)
        return true
    }

    fun leave() {
        MeshHub.stop(); MeshService.stop(app)
        engine = null; place = null; tick++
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
