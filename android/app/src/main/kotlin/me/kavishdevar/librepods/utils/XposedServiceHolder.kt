package me.kavishdevar.librepods.utils

import io.github.libxposed.service.XposedService

object XposedServiceHolder {
    @Volatile var service: XposedService? = null
}
