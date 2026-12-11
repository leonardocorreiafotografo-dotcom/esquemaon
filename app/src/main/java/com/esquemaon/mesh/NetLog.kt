package com.esquemaon.mesh

/** Registro curto da conexão (só para as ferramentas de teste). Fica na memória, nunca sai do aparelho. */
object NetLog {
    private val lines = ArrayDeque<String>()

    @Synchronized fun log(s: String) {
        lines.addLast(s); while (lines.size > 80) lines.removeFirst()
    }
    @Synchronized fun logText(): String = lines.joinToString("\n")
}
