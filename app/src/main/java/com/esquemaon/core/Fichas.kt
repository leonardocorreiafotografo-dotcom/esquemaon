package com.esquemaon.core

/** Fichas (botões prontos). Sem texto livre antes do aceite. */
object Fichas {
    private val ice = mapOf(
        Intent.CONVERSAR to listOf("Oi! Posso trocar uma ideia com você?", "Curti seu astral. Bora conversar?", "Tô por aqui, quer bater um papo?"),
        Intent.BEBER to listOf("Bora pegar uma bebida?", "Pago a próxima rodada, topa?", "Tô com sede de boa companhia. Vamos ao bar?"),
        Intent.DANCAR to listOf("Bora dançar essa?", "Essa música pede companhia. Topa?", "Te encontro na pista?"),
        Intent.CURTIR to listOf("Bora curtir a noite juntos?", "Tô a fim de aproveitar a noite. Topa?", "Sem pressão: vamos ver onde a noite vai dar?"),
        Intent.AMIZADE to listOf("Vamos fazer amizade?", "Tô com uma turma legal, quer chegar?", "Só passando pra dar um oi, bom show!"),
    )

    fun quebraGelo(i: Intent): List<String> = ice[i] ?: emptyList()

    private val toneText = mapOf(
        Tone.EDUCADO to "Prefiro uma aproximação educada e tranquila.",
        Tone.ROMANTICO to "Pode chegar com um clima romântico.",
        Tone.BRINCALHAO to "Pode chegar de um jeito brincalhão.",
        Tone.DIRETO to "Pode ser direto, sem rodeios.",
    )

    fun tom(t: Tone): String = toneText[t] ?: ""

    /** Fichas de apresentação do Esquema de Amigo (A escolhe uma). */
    val apresentacao: List<String> = listOf(
        "Gente boa demais.",
        "Pessoa de confiança, pode chegar.",
        "Tá solteiro(a) e paga a rodada.",
        "Companhia garantida pra noite toda.",
    )

    /** Pontos de encontro padrão se o lugar não definir os dele. */
    val zonasPadrao: List<String> = listOf("Entrada", "Balcão do bar", "Pista", "Área externa")

    const val EXPIRADO = "Sem resposta é normal: a pessoa pode estar dançando, sem sinal ou só não estar a fim. Ninguém fica sabendo. Siga a noite e chame outra pessoa."
    const val ESQUEMA_DEU_CERTO = "Esquema deu certo!"
}
