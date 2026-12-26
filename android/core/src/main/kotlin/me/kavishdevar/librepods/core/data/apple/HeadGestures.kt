package me.kavishdevar.librepods.core.data.apple

import kotlinx.serialization.Serializable

@Serializable
data class HeadGestures(val nod: Boolean = true, val shake: Boolean = true) {
    val enabled get() = nod || shake
    fun allows(vertical: Boolean) = if (vertical) nod else shake

    companion object {
        val None = HeadGestures(nod = false, shake = false)
        val Both = HeadGestures()
    }
}
