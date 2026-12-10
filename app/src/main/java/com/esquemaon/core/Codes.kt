package com.esquemaon.core

/** Códigos fixos (vão no pacote como 1 byte). Os rótulos ficam só no app. */
enum class Gender(val code: Int, val label: String) {
    HOMEM(1, "Homem"), MULHER(2, "Mulher"), OUTRO(3, "Outro");
    companion object { fun of(c: Int): Gender = entries.firstOrNull { it.code == c } ?: OUTRO }
}

/** Tipo de perfil. */
enum class Kind(val code: Int, val label: String) {
    INDIVIDUAL(0, "Individual"), CASAL(1, "Casal");
    companion object { fun of(c: Int): Kind = entries.firstOrNull { it.code == c } ?: INDIVIDUAL }
}

/** "Me interesso por": filtro interno, nunca transmitido. */
enum class Interest(val code: Int, val label: String) {
    HOMEM(1, "Homem"), MULHER(2, "Mulher"), CASAIS(3, "Casais"), OUTRO(4, "Outro");
    companion object { fun of(c: Int): Interest? = entries.firstOrNull { it.code == c } }
}

enum class AgeBand(val code: Int, val label: String) {
    A18_25(1, "18–25"), A26_35(2, "26–35"), A36_45(3, "36–45"), A46_55(4, "46–55"), A56(5, "56+");
    companion object { fun of(c: Int): AgeBand = entries.firstOrNull { it.code == c } ?: A18_25 }
}

/** Intenção do momento (sem opções de natureza sexual). */
enum class Intent(val code: Int, val label: String) {
    CONVERSAR(1, "Conversar"), BEBER(2, "Companhia pra beber"), DANCAR(3, "Dançar"), AMIZADE(4, "Fazer amizade"), CURTIR(5, "Curtir a noite");
    companion object { fun of(c: Int): Intent = entries.firstOrNull { it.code == c } ?: CONVERSAR }
}

/** Maioridade pela data de nascimento (dd/mm/aaaa). Não prova nada sozinha, mas é bem mais séria que uma caixinha. */
object Birth {
    /** Devolve a idade em anos, ou null se a data não existir ou for absurda. */
    fun age(text: String, y: Int, m: Int, d: Int): Int? {
        val t = text.trim()
        val parts = t.split("/")
        if (parts.size != 3 || parts[2].length != 4) return null
        val dd = parts[0].toIntOrNull() ?: return null; val mm = parts[1].toIntOrNull() ?: return null; val yy = parts[2].toIntOrNull() ?: return null
        if (mm !in 1..12 || dd < 1 || yy < 1900 || yy > y) return null
        val dim = intArrayOf(31, if ((yy % 4 == 0 && yy % 100 != 0) || yy % 400 == 0) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        if (dd > dim[mm - 1]) return null
        var a = y - yy
        if (m < mm || (m == mm && d < dd)) a--
        return if (a < 0 || a > 110) null else a
    }
}

/** Cor do encontro: as duas pessoas abrem a mesma cor na tela e se reconhecem de longe. Mesma dupla + mesma noite = mesma cor. */
object MeetColor {
    val names = listOf("Vermelho", "Laranja", "Amarelo", "Verde", "Azul-claro", "Azul", "Roxo", "Rosa")
    val argb = longArrayOf(0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF29B6F6, 0xFF3949AB, 0xFF8E24AA, 0xFFEC407A)
    fun index(a: String, b: String, day: Long): Int {
        val key = listOf(a, b).sorted().joinToString("|") + "|$day"
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return (h[0].toInt() and 0xFF) % names.size
    }
}

/** Quem pode me ver no radar. Vale em qualquer lugar, dentro ou fora de um lugar. */
enum class Vis(val code: Int, val title: String, val desc: String) {
    CHOSEN(0, "Só quem eu escolho", "Como na festa: você olha o salão inteiro sem ser visto. Quando alguém te interessar, o app vai até a pessoa por você, como aquela amiga que chegava e fazia o esquema. Sua foto só aparece para quem você chamar."),
    PLACE(1, "Quem está no mesmo lugar", "Quem está na mesma festa ou lugar que você pode te ver, como na pista. Fora de um lugar você some do radar. Bom para quem quer ser notado só por quem está ali."),
    ALL(2, "Todo mundo perto", "Vitrine: qualquer pessoa no radar a até 100 m vê sua foto, mesmo antes de você chegar a um lugar. Mais chance de ser chamado(a), menos controle sobre quem te vê.");
    companion object { fun of(c: Int): Vis? = entries.firstOrNull { it.code == c } }
}

/** Tom da aproximação, escolhido por quem aceitou. Sem nenhuma opção de contato físico. */
enum class Tone(val code: Int, val label: String) {
    EDUCADO(1, "Educado"), ROMANTICO(2, "Romântico"), BRINCALHAO(3, "Brincalhão"), DIRETO(4, "Direto");
    companion object { fun of(c: Int): Tone = entries.firstOrNull { it.code == c } ?: EDUCADO }
}

/** O que dá para ver de outra pessoa (cartão) para decidir se aparece na grade. */
data class CardInfo(
    val pseudo: String,
    val kind: Kind,
    val gender: Gender,
    val age: AgeBand,
    val intent: Intent,
)

/** Filtros que a pessoa escolhe na grade. Conjunto vazio = sem filtro. */
data class GridFilter(
    val genders: Set<Gender> = emptySet(),
    val ages: Set<AgeBand> = emptySet(),
    val intents: Set<Intent> = emptySet(),
)

object Filters {
    /** O interesse de quem olha cobre este cartão? Casal só aparece para quem marcou "Casais". */
    fun matchesInterest(mine: Set<Interest>, other: CardInfo): Boolean {
        if (other.kind == Kind.CASAL) return Interest.CASAIS in mine
        return when (other.gender) {
            Gender.HOMEM -> Interest.HOMEM in mine
            Gender.MULHER -> Interest.MULHER in mine
            Gender.OUTRO -> Interest.OUTRO in mine
        }
    }

    /** Aparece na minha grade? Interesse e filtros (o interesse de gênero nunca sai do aparelho). */
    fun visibleInGrid(mine: Set<Interest>, f: GridFilter, other: CardInfo): Boolean =
        matchesInterest(mine, other) &&
            (f.genders.isEmpty() || other.gender in f.genders) &&
            (f.ages.isEmpty() || other.age in f.ages) &&
            (f.intents.isEmpty() || other.intent in f.intents)

    /** Ao receber um interesse: se o remetente não combina com o meu interesse, descarta em silêncio. */
    fun acceptsInterestFrom(mine: Set<Interest>, sender: CardInfo): Boolean = matchesInterest(mine, sender)
}

/** O "dia da noite" conta a partir das 6h: uma festa que vai até as 5h pertence à noite anterior. */
object Night {
    const val ROLLOVER_MS = 6 * 3600_000L
    fun day(nowMs: Long, tzOffsetMs: Long): Long = Math.floorDiv(nowMs + tzOffsetMs - ROLLOVER_MS, 86_400_000L)
}

/** Perfil: só entra no lugar com foto do dia e "me interesso por" preenchido. */
object Gate {
    fun canEnter(photoDay: Long, today: Long, interests: Set<Interest>, adult: Boolean): Boolean =
        adult && interests.isNotEmpty() && photoDay == today
}

/** Com quem o interesse em um casal acontece. */
object Couple {
    const val BOTH = 0      // com o casal (conjunto)
    const val SHE = 1       // só com ela
    const val HE = 2        // só com ele

    /** Opções disponíveis: "só ela / só ele" só existem quando há exatamente uma mulher / um homem no casal. */
    fun options(genders: List<Gender>): List<Int> {
        val o = arrayListOf(BOTH)
        if (genders.count { it == Gender.MULHER } == 1) o += SHE
        if (genders.count { it == Gender.HOMEM } == 1) o += HE
        return o
    }

    fun label(mode: Int) = when (mode) { SHE -> "Só com ela"; HE -> "Só com ele"; else -> "Com o casal" }

    /** Índices (na ordem dos membros) que recebem o interesse. */
    fun pick(genders: List<Gender>, mode: Int): List<Int> = when (mode) {
        SHE -> genders.indexOf(Gender.MULHER).takeIf { it >= 0 }?.let { listOf(it) } ?: genders.indices.toList()
        HE -> genders.indexOf(Gender.HOMEM).takeIf { it >= 0 }?.let { listOf(it) } ?: genders.indices.toList()
        else -> genders.indices.toList()
    }
}
