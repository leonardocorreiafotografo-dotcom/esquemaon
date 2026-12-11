package com.esquemaon

import android.content.Context
import com.esquemaon.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TimeZone

/** Perfil guardado só neste aparelho. Só a foto e o "me interesso por" precisam ser do dia. */
data class Profile(
    var nick: String = "",
    var phrase: String = "",
    var gender: Gender = Gender.OUTRO,
    var age: AgeBand = AgeBand.A18_25,
    var intent: Intent = Intent.CONVERSAR,
    var interests: Set<Interest> = emptySet(),
    var adult: Boolean = false,
    var coupleId: String = "",      // vazio = Individual
    var member: Int = 1,
    var photoDay: Long = -1,
    var clothing: String = "",
) {
    val isCouple get() = coupleId.isNotEmpty()
}

object ProfileStore {
    private const val KEY = "profile"
    private fun dir(ctx: Context) = File(ctx.filesDir, "eo_photos").also { it.mkdirs() }

    fun today(): Long {
        val now = System.currentTimeMillis()
        return Night.day(now, TimeZone.getDefault().getOffset(now).toLong())
    }

    fun load(): Profile = try {
        val j = JSONObject(Prefs.getString(KEY, "{}"))
        Profile(
            j.optString("n"), j.optString("f"), Gender.of(j.optInt("g", 3)), AgeBand.of(j.optInt("a", 1)), Intent.of(j.optInt("i", 1)),
            (j.optJSONArray("w")?.let { a -> (0 until a.length()).mapNotNull { Interest.of(a.getInt(it)) } } ?: emptyList()).toSet(),
            j.optBoolean("ad"), j.optString("c"), j.optInt("m", 1), j.optLong("pd", -1), j.optString("cl"),
        )
    } catch (_: Exception) { Profile() }

    fun save(p: Profile) {
        val j = JSONObject().put("n", p.nick).put("f", p.phrase).put("g", p.gender.code).put("a", p.age.code).put("i", p.intent.code)
            .put("w", JSONArray(p.interests.map { it.code })).put("ad", p.adult).put("c", p.coupleId).put("m", p.member)
            .put("pd", p.photoDay).put("cl", p.clothing)
        Prefs.putString(KEY, j.toString())
    }

    fun photos(ctx: Context): List<ByteArray> =
        (0..2).mapNotNull { i -> File(dir(ctx), "p$i.jpg").takeIf { it.exists() }?.readBytes() }

    fun thumb(ctx: Context): ByteArray? = File(dir(ctx), "t.jpg").takeIf { it.exists() }?.readBytes()

    /** Guarda a foto do dia (a primeira apaga as antigas; as seguintes se somam, até 3). */
    fun addPhoto(ctx: Context, r: Photos.Result, p: Profile): Boolean {
        val d = dir(ctx)
        if (p.photoDay != today()) {
            d.listFiles()?.forEach { it.delete() }
            p.photoDay = today()
        }
        val n = (0..2).count { File(d, "p$it.jpg").exists() }
        if (n >= 3) return false
        File(d, "p$n.jpg").writeBytes(r.big)
        if (n == 0) File(d, "t.jpg").writeBytes(r.thumb)
        save(p)
        return true
    }

    fun clearPhotos(ctx: Context, p: Profile) {
        dir(ctx).listFiles()?.forEach { it.delete() }
        p.photoDay = -1; save(p)
    }

    /** Foto "do dia" só vale hoje; amanhã tem que tirar outra. */
    fun photoOk(ctx: Context, p: Profile): Boolean = p.photoDay == today() && thumb(ctx) != null
}
