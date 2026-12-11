package com.esquemaon

import com.esquemaon.core.*

/*
 * Retratos imutáveis do estado, que as telas observam por StateFlow. O Engine e o CrewBook são mutáveis e mudam em outras
 * threads; a cada mudança o Session monta um retrato novo e só quem mudou de fato redesenha (comparação por igualdade).
 */

/** Uma pessoa como a tela a vê. */
data class PeerUi(
    val pseudo: String, val nick: String, val thumb: ByteArray?, val photos: List<ByteArray>,
    val kind: Kind, val gender: Gender, val age: AgeBand, val intent: Intent, val phrase: String,
    val coupleId: String, val member: Int,
    /** Dentro do mesmo lugar que eu (visto pelo grupo de dentro). */
    val insideHere: Boolean,
    /** Dentro de algum lugar (o meu ou outro). */
    val inside: Boolean,
    /** Aparece com foto (não é só ponto). */
    val vis: Boolean,
    val seesPhoto: Boolean,
    val canReach: Boolean,
    val lat: Double, val lng: Double, val dv: String,
    /** É da minha galera. */
    val friend: Boolean,
)

data class InUi(
    val id: String, val from: PeerUi?, val receivedAt: Long, val waitMs: Long,
    val viaNick: String?, val ficha: Int, val mode: Int,
)

data class OutUi(
    val id: String, val target: PeerUi?, val state: OutState, val sentAt: Long, val waitMs: Long, val acceptedAt: Long,
    val viaFriend: Boolean, val acceptedByNick: String,
)

data class IntroUi(val id: String, val friendNick: String, val target: PeerUi?, val ficha: Int)

data class MsgUi(val mid: String, val mine: Boolean, val kind: MsgKind, val text: String, val ts: Long, val status: Int)

data class RoleUi(
    val id: String, val peer: PeerUi?, val iAccepted: Boolean, val stage: Stage, val zone: Int,
    val msgs: List<MsgUi>, val colorOpen: Boolean, val startedAt: Long, val canAsk: Boolean, val canText: Boolean,
    val colorIndex: Int,
)

data class MateUi(
    val key: String, val pseudo: String, val nick: String, val thumb: ByteArray?, val status: CrewStatus,
    val place: String, val fresh: Boolean, val nearby: Boolean, val single: Boolean,
)

data class CrewUi(val crew: Crew, val mates: List<MateUi>, val point: MeetPoint?)

/** Conexão: internet com o servidor, permissão de localização e se o GPS tem leitura boa agora. */
data class NetUi(val online: Boolean = false, val locPerm: Boolean = false, val gpsOk: Boolean = false, val crewOk: Boolean = true)

/** Alguém perto que o radar do servidor achou mas não mandou perfil (ex.: PWA do iPhone): só um ponto, em metros de mim. */
data class DotUi(val id: String, val east: Double, val north: Double)

/** O que falta para poder aparecer (Discreto ou Visível). */
data class ReadyUi(val adult: Boolean, val nick: Boolean, val photo: Boolean, val interests: Boolean) {
    val ok get() = adult && nick && photo && interests
}

data class Snap(
    val started: Boolean = false,
    val presence: Presence = Presence.INVISIVEL,
    val ready: ReadyUi = ReadyUi(false, false, false, false),
    val blockedToday: Boolean = false,
    val profile: Profile = Profile(),
    val myThumb: ByteArray? = null,
    val place: Place? = null,
    val hosting: Place? = null,
    val viewR: Int = Reach.DEF,
    val filter: GridFilter = GridFilter(),
    val net: NetUi = NetUi(),
    val people: List<PeerUi> = emptyList(),
    val far: List<PeerUi> = emptyList(),
    val dots: List<DotUi> = emptyList(),
    val loose100: Int = 0,
    val inbox: List<InUi> = emptyList(),
    val sent: List<OutUi> = emptyList(),
    val intros: List<IntroUi> = emptyList(),
    val accepted: InUi? = null,
    /** Aviso curto e passageiro do motor ("interesse expirado", resposta do casal). */
    val notice: String? = null,
    val role: RoleUi? = null,
    val crews: List<CrewUi> = emptyList(),
    val myStatus: CrewStatus = CrewStatus.LONGE,
    /** Meu par (perfil Casal), quando está por perto. */
    val partner: PeerUi? = null,
    val connections: List<Connection> = emptyList(),
    val active: Int = 0,
    val sentTonight: Int = 0,
    val canSend: Boolean = false,
) {
    /** Número no ícone de Esquemas: o que pede resposta minha. */
    val badge: Int get() = inbox.size + intros.size + sent.count { it.state == OutState.ACEITO } + (if (role != null) 1 else 0)
}
