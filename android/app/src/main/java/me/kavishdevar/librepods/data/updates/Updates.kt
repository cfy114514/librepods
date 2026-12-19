package me.kavishdevar.librepods.data.updates

import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.screens.AirPodsSettingsScreenPreviewMaterial
import me.kavishdevar.librepods.presentation.screens.EqualizerScreenPreviewApple
import me.kavishdevar.librepods.presentation.screens.EqualizerScreenPreviewMaterial
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem

val update1_0_0 = listOf(
    UpdateItem(R.string.material3e, R.string.update_m3e_description) { AirPodsSettingsScreenPreviewMaterial() },
    UpdateItem(R.string.equalizer, R.string.update_equalizer_description) {
        when (LocalDesignSystem.current) {
            DesignSystem.Apple -> EqualizerScreenPreviewApple()
            DesignSystem.Material -> EqualizerScreenPreviewMaterial()
        }
    }
)

val updates = update1_0_0
