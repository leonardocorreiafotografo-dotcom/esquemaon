package com.esquemaon.mesh

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf

/** Estado do Bluetooth que a interface observa (substitui o AppState do TunnelBox). */
object MeshState {
    val meshRssi = mutableStateOf<Map<String, Int>>(emptyMap())
    val meshError = mutableStateOf<String?>(null)
    val meshOnline = mutableStateOf(false)
    val meshNeighbors = mutableIntStateOf(0)
    private val lines = ArrayDeque<String>()

    @Synchronized fun log(s: String) {
        lines.addLast(s); while (lines.size > 80) lines.removeFirst()
    }
    @Synchronized fun logText(): String = lines.joinToString("\n")
}
