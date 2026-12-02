package android.provider

import android.content.ContentResolver

object Settings {
    object Global {
        const val BOOT_COUNT = "boot_count"
        fun getInt(resolver: ContentResolver, name: String, fallback: Int): Int =
            if (name == BOOT_COUNT && resolver.bootCount >= 0) resolver.bootCount else fallback
    }
}
