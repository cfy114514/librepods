package me.kavishdevar.librepods.data

interface XposedRemotePref {
    fun getBoolean(key: String, def: Boolean): Boolean
}
