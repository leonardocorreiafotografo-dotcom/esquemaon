package com.esquemaon

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.annotation.StringRes
import com.esquemaon.core.*
import com.esquemaon.mesh.CrewBook
import com.esquemaon.mesh.CrewSelf
import com.esquemaon.mesh.E2E
import com.esquemaon.mesh.Engine
import com.esquemaon.mesh.Me
import com.esquemaon.mesh.MeshHub
import com.esquemaon.mesh.Peer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Controlador do app. Guarda o Engine (radar e esquemas), o CrewBook (galeras) e o lugar, e publica para as telas um
 * retrato imutável ([Snap]) num StateFlow. As telas nunca leem o Engine direto: só o retrato, e agem pelas funções daqui.
 *
 * Tudo vai pela internet (servidor de repasse). Quem está perto sai do GPS: posição aproximada (borrada) e canais por
 * região. Sem permissão de localização, o app funciona dentro de lugares (QR) e com a galera, mas não no radar de fora.
 */
object Session {
    lateinit var app: Context
        private set
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(Snap())
    val state: StateFlow<Snap> = _state.asStateFlow()

    /** Avisos curtos (barra embaixo da tela) no lugar dos Toasts. */
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    /** Aba que uma notificação ou ação pediu para abrir (0 Radar, 1 Galera, 2 Esquemas, 3 Eu). */
    private val _goTab = MutableSharedFlow<Int>(replay = 1, extraBufferCapacity = 4)
    val goTab: SharedFlow<Int> = _goTab.asSharedFlow()

    var profile = Profile()
        private set
    private var engine: Engine? = null
    private var crews: CrewBook? = null
    private var place: Place? = null
    private var filter = GridFilter()
    private var lastIncoming = 0
    private var pending = false
    /** App na tela: radar a cada 3 s e GPS rápido; fora da tela, a cada 20 s (poupa bateria). */
    @Volatile var foreground = false
        set(v) { val was = field; field = v; if (was != v && ::app.isInitialized && engine != null) main.post { Places.watch(app, fast = v) } }

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        profile = ProfileStore.load()
        publish()
    }

    fun openTab(i: Int) { _goTab.tryEmit(i) }

    fun say(@StringRes id: Int, vararg args: Any) { _notices.tryEmit(app.getString(id, *args)) }

    // ------------------------------------------------------------------ retrato

    /** Pede um retrato novo; várias mudanças seguidas viram um só (no próximo quadro da thread principal). */
    fun changed() {
        if (pending) return
        pending = true
        main.post { pending = false; publish() }
    }

    private fun publish() {
        val e = engine
        val ctxOk = ::app.isInitialized
        val pr = profile.copy()
        val photoOk = ctxOk && ProfileStore.photoOk(app, pr)
        val ready = ReadyUi(pr.adult, pr.nick.isNotBlank(), photoOk, pr.interests.isNotEmpty())
        val mesh = NetUi(online = MeshHub.relayOnline(), locPerm = ctxOk && Places.hasPerm(app), gpsOk = Places.gpsGood(), crewOk = MeshHub.topicsOk())
        val base = Snap(
            started = e != null, presence = e?.presence ?: presenceSaved(), ready = ready, blockedToday = offToday(),
            profile = pr, myThumb = if (ctxOk) ProfileStore.thumb(app) else null, place = place, hosting = e?.hosting,
            viewR = viewR, filter = filter, net = mesh, connections = connections(), myStatus = myStatus,
        )
        if (e == null) { _state.value = base; return }
        val friendIds = crews?.friends()?.map { it.pseudo }?.toSet().orEmpty()
        fun ui(p: Peer?): PeerUi? = p?.let { peerUi(e, it, friendIds) }
        val now = System.currentTimeMillis()
        val visibleList = if (e.presence != Presence.INVISIVEL) e.grid(filter) else e.present()
        val r = e.role
        val st = crews
        _state.value = base.copy(
            people = visibleList.map { peerUi(e, it, friendIds) },
            far = e.far().map { peerUi(e, it, friendIds) },
            dots = MeshHub.nearby.values.filter { it.id !in e.peers && it.id !in e.hidden }.map { DotUi(it.id, it.east, it.north) },
            loose100 = e.looseWithin(100.0),
            inbox = e.inbox.visible().map { InUi(it.id, ui(e.peers[it.from]), it.receivedAt, it.waitMs, it.viaNick.ifBlank { it.viaFriend?.let { v -> e.known(v)?.nick } } , it.introFicha, it.mode) },
            sent = e.sender.list().filter { it.state == OutState.ENVIADO || it.state == OutState.ACEITO }.map {
                OutUi(it.id, ui(e.peers[it.target]), it.state, it.sentAt, it.waitMs, it.acceptedAt, it.viaFriend != null, e.peers[it.acceptedBy.ifEmpty { it.target }]?.nick.orEmpty())
            },
            intros = e.intros.pending().map { IntroUi(it.id, e.known(it.friend)?.nick.orEmpty(), ui(e.peers[it.target]), it.ficha) },
            accepted = e.inbox.accepted?.let { InUi(it.id, ui(e.peers[it.from]), it.receivedAt, it.waitMs, null, it.introFicha, it.mode) },
            notice = when {
                now - e.expiredNotice < 6_000L -> Fichas.EXPIRADO
                e.coupleNotice?.let { now - it.second < 8_000L } == true -> e.coupleNotice?.first
                else -> null
            },
            role = r?.let { rs ->
                RoleUi(
                    rs.id, ui(e.peers[rs.peer]), rs.iAccepted, rs.stage, rs.zone,
                    rs.msgs.map { MsgUi(it.mid, it.mine, it.kind, it.text, it.ts, it.status) }, rs.colorOpen, rs.startedAt,
                    rs.iAccepted && rs.canSend(MsgKind.ASK), rs.allowed(MsgKind.TEXT, "x", rs.iAccepted),
                    MeetColor.index(e.me.pseudo, rs.peer, ProfileStore.today() * 31 + rs.id.hashCode()),
                )
            },
            crews = st?.crews().orEmpty().map { c ->
                val near = e.present().map { it.pseudo }.toSet()
                CrewUi(c, st!!.mates(c.id).map { m ->
                    MateUi(m.pseudo + c.id, m.pseudo, m.nick, m.thumb, m.status, m.place, st.fresh(m), m.pseudo in near, m.single)
                }, st.state(c.id)?.point?.takeIf { it.text.isNotBlank() })
            },
            partner = if (pr.isCouple) e.present().firstOrNull { it.coupleId.isNotEmpty() && it.coupleId == e.me.coupleId }?.let { peerUi(e, it, friendIds) } else null,
            active = e.sender.activeCount(), sentTonight = e.sender.sentTonight, canSend = e.sender.canSend(),
        )
    }

    private fun peerUi(e: Engine, p: Peer, friends: Set<String>) = PeerUi(
        p.pseudo, p.nick, p.thumb, p.photos.filter { it.isNotEmpty() }, p.card.kind, p.card.gender, p.card.age, p.card.intent, p.phrase,
        p.coupleId, p.member, e.isInside(p), e.isInside(p) || p.inside, p.vis, e.seesPhoto(p), e.canReach(p), p.lat, p.lng, p.dv, p.pseudo in friends,
    )

    // ------------------------------------------------------------------ presença (um seletor só)

    /** "Não deu certo": fica fora do radar até as 06:00. */
    fun offToday() = Prefs.getLong("off_day", -1) == ProfileStore.today()

    /** A escolha vale só para esta noite: numa noite nova o app começa Invisível. */
    private fun presenceSaved(): Presence =
        if (Prefs.getLong("presence_day", -1) == ProfileStore.today()) Presence.of(Prefs.getInt("presence", 0)) ?: Presence.INVISIVEL else Presence.INVISIVEL

    fun canAppear() = !offToday() && Gate.canEnter(if (ProfileStore.photoOk(app, profile)) ProfileStore.today() else -1, ProfileStore.today(), profile.interests, profile.adult) && profile.nick.isNotBlank()

    /** Muda a presença. Discreto e Visível pedem perfil pronto (18+, apelido, foto de hoje e "me interesso por"). */
    fun setPresence(p: Presence): Boolean {
        val e = engine ?: return false
        if (p != Presence.INVISIVEL && !canAppear()) { say(if (offToday()) R.string.msg_off_today else R.string.msg_profile_first); return false }
        Prefs.putInt("presence", p.code); Prefs.putLong("presence_day", ProfileStore.today())
        if (p != Presence.INVISIVEL) fillMe(e, profile)
        e.presence = p
        if (p == Presence.INVISIVEL) Places.leave() else Places.beat()
        crews?.announce()
        changed()
        return true
    }

    /** Alcance de visão fora de um lugar: 25, 50 (padrão) ou 100 m. */
    val viewR: Int get() = Prefs.getInt("view_r", Reach.DEF).coerceIn(Reach.MIN, Reach.MAX)
    fun setViewR(v: Int) { Prefs.putInt("view_r", v.coerceIn(Reach.MIN, Reach.MAX)); engine?.viewR = viewR; engine?.sendPresence(); changed() }

    fun setFilter(f: GridFilter) { filter = f; changed() }

    fun blockToday() { Prefs.putLong("off_day", ProfileStore.today()); setPresence(Presence.INVISIVEL) }
    fun clearBlock() { Prefs.putLong("off_day", -1); changed() }

    // ------------------------------------------------------------------ início

    /** Apelido interno e chaves fixos durante a noite (mesmo reabrindo o app): sem bolinhas fantasmas. */
    private fun nightIdentity(): Triple<String, java.security.KeyPair, String> {
        val day = ProfileStore.today()
        val install = installId()
        val aid = try { android.provider.Settings.Secure.getString(app.contentResolver, android.provider.Settings.Secure.ANDROID_ID) } catch (_: Exception) { null }
        val dv = Crew.sha("EODV|${if (aid.isNullOrBlank()) install else aid}|$day").take(12)
        if (Prefs.getLong("night_day", -1) == day) {
            val pub = E2E.pubFromString(Prefs.getString("night_pub", ""))
            val priv = try { E2E.privFromBytes(java.util.Base64.getDecoder().decode(Prefs.getString("night_priv", ""))) } catch (_: Exception) { null }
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

    private fun installId(): String {
        var install = Prefs.getString("install", "")
        if (install.isEmpty()) { install = Crew.hex(12); Prefs.putString("install", install) }
        return install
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

    /** Liga o núcleo (internet: radar, galeras, lugares, conversa) e o GPS, se a permissão de localização já foi dada. */
    fun start() {
        if (engine != null) { enableLocation(); return }
        val (ps, kp, dv) = nightIdentity()
        val me = Me(ps, Kind.INDIVIDUAL, Gender.OUTRO, AgeBand.A18_25, Intent.CONVERSAR, "", emptySet(), ByteArray(0), emptyList(), dv = dv)
        val e = Engine(me, kp, Clock { System.currentTimeMillis() }, SimWire)
        fillMe(e, profile)
        e.onChange = { changed(); checkIncoming() }
        val day = ProfileStore.today()
        if (Prefs.getLong("hidden_day", -1) == day) {
            e.hidden.addAll(Prefs.getString("hidden_list", "").split(",").filter { it.isNotEmpty() })
            e.hiddenDv.addAll(Prefs.getString("hidden_dv", "").split(",").filter { it.isNotEmpty() })
        }
        e.onHide = { Prefs.putLong("hidden_day", day); Prefs.putString("hidden_list", e.hidden.joinToString(",")); Prefs.putString("hidden_dv", e.hiddenDv.joinToString(",")) }
        e.onEvent = { k -> onEngineEvent(e, k) }
        e.blur = { Places.blurred() }
        e.viewR = viewR; e.myPos = { Places.loc ?: if (Places.sim) SimBots.center() else null }
        val cb = CrewBook(Clock { System.currentTimeMillis() }, { c, j -> if (c.id == SimBots.CREW_ID) SimBots.fromCrew(j) else MeshHub.sendCrew(c, j) }) { c -> crewSelf(e, c) }
        cb.load(loadCrews())
        cb.onChange = { e.setFriends(cb.friends()); changed() }
        cb.onPoint = { c, p -> say(R.string.msg_crew_point, c.name, p.text); Notify.show(app, "pt") }
        e.setFriends(cb.friends())
        engine = e; crews = cb
        if (Places.sim) SimBots.start()
        MeshHub.where = { Places.loc }
        MeshHub.accuracy = { Places.acc }
        MeshHub.fast = { foreground }
        MeshHub.onNear = { changed() }
        MeshHub.start(place?.key, e, cb)
        enableLocation()
        val saved = presenceSaved()
        if (saved != Presence.INVISIVEL && canAppear()) e.presence = saved
        place?.let { e.enterPlace() }
        changed()
    }

    /**
     * Permissão de localização dada: liga o GPS contínuo (posição para o radar) e o aviso fixo que mantém o app ligado
     * com a tela apagada (para receber esquemas e mensagens da galera).
     */
    fun enableLocation() {
        if (engine == null || !Places.hasPerm(app)) return
        Places.watch(app, fast = foreground)
        NightService.start(app)
        MeshHub.refreshRadar()
        changed()
    }

    private fun onEngineEvent(e: Engine, k: String) {
        when (k) {
            "done" -> {
                e.lastEnded?.let { (_, nick) -> addConnection(nick) }
                setPresence(Presence.INVISIVEL)
                say(R.string.msg_done)
            }
            "nok" -> { say(R.string.msg_nok); refreshRadar() }
            else -> { Notify.show(app, k); if (k == "go") openTab(2) }
        }
    }

    /** Depois de mudar o perfil, atualiza o que os outros veem. */
    fun editProfile(f: Profile.() -> Unit) {
        profile.f(); ProfileStore.save(profile)
        engine?.let { e -> fillMe(e, profile); if (e.visible) e.sendPresence() }
        changed()
    }

    fun photosChanged() { engine?.let { e -> fillMe(e, profile); if (e.visible) e.sendPresence() }; crews?.announce(withThumb = true); changed() }

    fun refreshRadar() { val e = engine ?: return; MeshHub.refreshRadar(); e.refreshPeers(); changed() }

    // ------------------------------------------------------------------ lugar

    fun currentPlace(): Place? = place

    fun joinPlace(p: Place) {
        val e = engine ?: return
        place = p; MeshHub.setPlace(p.key); e.enterPlace()
        say(if (e.presence == Presence.INVISIVEL) R.string.msg_in_place_invisible else R.string.msg_in_place, p.name.ifBlank { app.getString(R.string.place_generic) })
        if (e.visible) Places.beat()
        crews?.announce()
        changed()
    }

    fun leavePlace(quiet: Boolean = false) {
        val e = engine ?: return
        Places.leave()
        val nome = place?.name?.ifBlank { null } ?: app.getString(R.string.place_generic)
        place = null; MeshHub.setPlace(null); e.leavePlace()
        if (!quiet) say(R.string.msg_left_place, nome)
        crews?.announce()
        changed()
    }

    /** A casa anuncia o lugar no radar (aparece como ponto maior para quem está perto). */
    fun host(p: Place?) { engine?.hosting = p; engine?.sendPresence(); changed(); if (p != null) Places.register(p) }

    // ------------------------------------------------------------------ esquemas (o Engine faz; aqui só repassa)

    fun peer(pseudo: String): Peer? = engine?.known(pseudo)
    fun members(pseudo: String): List<PeerUi> {
        val e = engine ?: return emptyList(); val p = e.peers[pseudo] ?: return emptyList()
        val f = crews?.friends()?.map { it.pseudo }?.toSet().orEmpty()
        return e.members(p).map { peerUi(e, it, f) }
    }
    fun askPhotos(pseudo: String) { val e = engine ?: return; e.peers[pseudo]?.let { e.askPhotos(it, true) } }

    fun sendInterest(pseudo: String, waitMin: Int, mode: Int): Boolean {
        val e = engine ?: return false; val p = e.peers[pseudo] ?: return false
        val ok = e.sendInterest(p, waitMin, mode = mode)
        say(if (ok) R.string.msg_interest_sent else R.string.msg_interest_fail)
        return ok
    }
    fun accept(id: String) { val ok = engine?.accept(id) == true; say(if (ok) R.string.msg_accepted else R.string.msg_gone) }
    fun decline(id: String) { engine?.decline(id) }
    fun block(pseudo: String) { engine?.blockPeer(pseudo); say(R.string.msg_blocked) }
    fun report(pseudo: String, dv: String, reason: String) { Places.report(pseudo, dv, reason); engine?.blockPeer(pseudo); say(R.string.msg_reported) }
    fun wantToMeet(id: String) { engine?.wantToMeet(id) }
    fun changeWait(id: String, m: Int) { engine?.changeWait(id, m); changed() }
    fun cancelInterest(id: String) { engine?.cancelInterest(id); changed() }

    /** Apresentar: peço ao [friend] (da minha galera) autorização para apresentá-lo a [target]. */
    fun proposeIntro(friend: String, target: String, ficha: Int) {
        val e = engine ?: return
        val f = e.known(friend); val t = e.peers[target]
        val ok = f != null && t != null && e.proposeIntro(f, t, ficha)
        say(if (ok) R.string.msg_intro_sent else R.string.msg_intro_fail)
    }
    fun authorizeIntro(id: String) { val ok = engine?.authorizeIntro(id, 10) == true; say(if (ok) R.string.msg_intro_ok else R.string.msg_gone) }
    fun declineIntro(id: String) { engine?.intros?.decline(id); changed() }
    /** Amigos da galera que posso apresentar a alguém (individuais, com chave). */
    fun introFriends(target: String): List<com.esquemaon.mesh.Friend> = crews?.friends().orEmpty().filter { it.single && it.pseudo != target }

    // conversa do encontro
    fun sendMsg(kind: MsgKind, text: String = ""): Boolean = engine?.sendMsg(kind, text) == true
    fun markRead() { engine?.markRead() }
    fun setZone(z: Int) { engine?.updateRole(zone = z) }
    fun setColor(open: Boolean) { engine?.setColor(open) }
    fun finishRole() { engine?.finishRole() }
    fun giveUp() { engine?.giveUp() }
    fun myIntent(): Intent = profile.intent

    // ------------------------------------------------------------------ galeras

    private var myStatus: CrewStatus = CrewStatus.of(Prefs.getInt("crew_status", 0))

    private fun crewSelf(e: Engine, c: Crew) = CrewSelf(
        mid = Crew.sha("EOG-MID|${installId()}|${c.id}").take(12), pseudo = e.me.pseudo, nick = profile.nick, pk = e.publicKey,
        thumb = ProfileStore.thumb(app), status = if (place != null) CrewStatus.NO_LUGAR else myStatus,
        place = place?.name.orEmpty(), single = !profile.isCouple,
    )

    fun setMyStatus(s: CrewStatus) { myStatus = s; Prefs.putInt("crew_status", s.code); crews?.announce(); changed() }

    private fun loadCrews(): List<Crew> = try {
        val a = JSONArray(Prefs.getString("crews", "[]"))
        (0 until a.length()).mapNotNull { i -> val j = a.getJSONObject(i); CrewCode.decode(j.optString("c"), j.optLong("t")) }
    } catch (_: Exception) { emptyList() }

    private fun saveCrews() {
        val a = JSONArray()
        val real = crews?.crews().orEmpty().filter { it.id != SimBots.CREW_ID }
        real.forEach { a.put(JSONObject().put("c", CrewCode.encode(it)).put("t", it.createdAt)) }
        Prefs.putString("crews", a.toString())
        if (crews != null) MeshHub.setCrews(real)
    }

    fun createCrew(name: String): Crew? {
        val cb = crews ?: return null
        val c = cb.create(name) ?: run { say(R.string.msg_crew_limit, Rules.CREW_MAX); return null }
        saveCrews(); cb.announce(c.id, withThumb = true); changed()
        return c
    }

    /** Entrar pelo convite (QR ou texto colado). */
    fun joinCrew(code: String): Boolean {
        val cb = crews ?: return false
        val c = CrewCode.decode(code, System.currentTimeMillis()) ?: run { say(R.string.msg_crew_bad_code); return false }
        if (cb.crews().any { it.id == c.id }) { say(R.string.msg_crew_already, c.name); return false }
        if (!cb.join(c)) { say(R.string.msg_crew_limit, Rules.CREW_MAX); return false }
        saveCrews(); say(R.string.msg_crew_joined, c.name); changed()
        return true
    }

    fun leaveCrew(id: String) { crews?.leave(id); saveCrews(); changed() }
    fun setCrewPoint(id: String, text: String) { crews?.setPoint(id, text, place?.name.orEmpty()); changed() }

    // ------------------------------------------------------------------ conexões (esquemas que deram certo)

    private fun connections(): List<Connection> = try {
        val a = JSONArray(Prefs.getString("connections", "[]"))
        (0 until a.length()).map { i -> val j = a.getJSONObject(i); Connection(j.optString("n"), j.optString("p"), j.optLong("d"), j.optLong("t")) }.sortedByDescending { it.at }
    } catch (_: Exception) { emptyList() }

    private fun addConnection(nick: String) {
        val list = connections().take(99) + Connection(nick.ifBlank { "?" }, place?.name.orEmpty(), ProfileStore.today(), System.currentTimeMillis())
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("n", it.nick).put("p", it.place).put("d", it.day).put("t", it.at)) }
        Prefs.putString("connections", a.toString()); changed()
    }

    fun forgetConnection(c: Connection) {
        val a = JSONArray(); connections().filter { it != c }.forEach { a.put(JSONObject().put("n", it.nick).put("p", it.place).put("d", it.day).put("t", it.at)) }
        Prefs.putString("connections", a.toString()); changed()
    }

    // ------------------------------------------------------------------ simulador (só em DEBUG ou com o modo de teste)

    /** Engine em uso, só para o simulador de teste (as telas não usam). */
    internal fun simEngine(): Engine? = engine
    /** Galera de teste do simulador: só na memória, nunca salva, nunca na internet. */
    internal fun simCrewStart(c: Crew) { val cb = crews ?: return; if (cb.crews().none { it.id == c.id }) { cb.load(cb.crews() + c); changed() } }
    internal fun simCrewIn(j: JSONObject) { crews?.handle(SimBots.CREW_ID, j) }
    internal fun simCrewEnd() { val cb = crews ?: return; if (cb.crews().any { it.id == SimBots.CREW_ID }) { cb.forget(SimBots.CREW_ID); changed() } }

    fun stopAll() {
        MeshHub.stop(); Places.unwatch(app); NightService.stop(app)
        engine = null; crews = null; place = null
        changed()
    }

    fun wipe() {
        stopAll(); Prefs.clearAll(); ProfileStore.clearPhotos(app, profile); profile = Profile(); changed()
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
