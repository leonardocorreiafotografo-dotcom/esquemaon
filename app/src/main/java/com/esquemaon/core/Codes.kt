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
    /** Nenhuma destas se confunde com as cores do app: verde e vermelho (lugares), roxo (a caminho), âmbar (movimentado), azul (eu no mapa). */
    val names = listOf("Laranja", "Ciano", "Rosa-choque", "Marrom", "Branco", "Cinza-escuro")
    val argb = longArrayOf(0xFFFF6D00, 0xFF00E5FF, 0xFFFF1493, 0xFF8D5524, 0xFFFFFFFF, 0xFF37474F)
    fun index(a: String, b: String, day: Long): Int {
        val key = listOf(a, b).sorted().joinToString("|") + "|$day"
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return (h[0].toInt() and 0xFF) % names.size
    }
}

/**
 * Presença: o ÚNICO controle de visibilidade do app (substitui o antigo ON/OFF, "ponto/visível", "só dentro/dentro e fora"
 * e "foto oculta"). Vale a regra "quem vê é visto": quem não mostra a foto também não vê a dos outros.
 *  - INVISIVEL: não anuncia nada. Só escuta o radar (vê pontos sem foto) e não troca esquema.
 *  - DISCRETO: fora de um lugar aparece só como ponto (sem foto, sem nome). Dentro de um lugar aparece com foto só para
 *    quem também está dentro.
 *  - VISIVEL: aparece com foto para quem está perto, dentro e fora do lugar.
 */
enum class Presence(val code: Int) {
    INVISIVEL(0), DISCRETO(1), VISIVEL(2);
    companion object { fun of(c: Int): Presence? = entries.firstOrNull { it.code == c } }
}

/** Alcance de visão fora de um lugar, medido pelo GPS: 50 m ou 100 m (padrão e limite do radar do servidor). */
object Reach {
    const val MIN = 50
    const val DEF = 100
    const val MAX = 100
    val LEVELS = listOf(MIN, MAX)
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
