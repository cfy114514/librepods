/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.Capability.*

open class AirPodsBase(
    val modelNumber: List<String>,
    val name: String,
    val displayName: String = "AirPods",
    val manufacturer: String = "Apple Inc.",
    val budCaseRes: Int,
    val budsRes: Int,
    val leftBudsRes: Int,
    val rightBudsRes: Int,
    val caseRes: Int,
    val capabilities: Set<Capability>,
    val connectionArtworkRes: Int? = null
) {
    internal constructor(
        numbers: List<String>, name: String, artwork: AirPodsArtwork = AirPodsArtwork.PRO,
        displayName: String = "AirPods", capabilities: Set<Capability> = emptySet()
    ) : this(numbers, name, displayName, budCaseRes = artwork.combined, budsRes = artwork.buds,
        leftBudsRes = artwork.left, rightBudsRes = artwork.right, caseRes = artwork.case,
        capabilities = capabilities, connectionArtworkRes = artwork.connection)
}

internal enum class AirPodsArtwork(
    val combined: Int, val buds: Int, val left: Int, val right: Int, val case: Int, val connection: Int? = null
) {
    PRO(R.drawable.airpods_pro_2, R.drawable.airpods_pro_2_buds, R.drawable.airpods_pro_2_left,
        R.drawable.airpods_pro_2_right, R.drawable.airpods_pro_2_case),
    FOUR(R.drawable.airpods_4, R.drawable.airpods_4_buds, R.drawable.airpods_4_left,
        R.drawable.airpods_4_right, R.drawable.airpods_4_case, R.drawable.airpods_4)
}
enum class Capability {
    LISTENING_MODE,
    CONVERSATION_AWARENESS,
    STEM_CONFIG,
    HEAD_GESTURES,
    LOUD_SOUND_REDUCTION,
    PPE,
    SLEEP_DETECTION,
    HEARING_AID,
    ADAPTIVE_AUDIO,
    ADAPTIVE_VOLUME,
    SWIPE_FOR_VOLUME,
    CUSTOM_EQ,
    CUSTOM_TRANSPARENCY,
    HRM
}

class AirPods : AirPodsBase(listOf("A1523", "A1722"), "AirPods 1")
class AirPods2 : AirPodsBase(listOf("A2032", "A2031"), "AirPods 2")
class AirPods3 : AirPodsBase(listOf("A2565", "A2564"), "AirPods 3", capabilities = setOf(HEAD_GESTURES))

class AirPods4 : AirPodsBase(
    listOf("A3053", "A3050", "A3054"), "AirPods 4", AirPodsArtwork.FOUR,
    capabilities = setOf(CUSTOM_EQ, HEAD_GESTURES, SLEEP_DETECTION, ADAPTIVE_VOLUME)
)

class AirPods4ANC : AirPodsBase(
    listOf("A3056", "A3055", "A3057"), "AirPods 4 (ANC)", AirPodsArtwork.FOUR,
    capabilities = setOf(CUSTOM_EQ, LISTENING_MODE, CONVERSATION_AWARENESS, HEAD_GESTURES,
        ADAPTIVE_AUDIO, SLEEP_DETECTION, ADAPTIVE_VOLUME, STEM_CONFIG)
)

// AirPods 5 reuse AirPods 4 artwork. The model numbers identify earbuds, not cases.
private fun airPods5Capabilities() = setOf(SLEEP_DETECTION, CUSTOM_EQ, LISTENING_MODE,
    CONVERSATION_AWARENESS, HEAD_GESTURES, ADAPTIVE_AUDIO, ADAPTIVE_VOLUME, STEM_CONFIG)

class AirPods5 : AirPodsBase(
    listOf("A3531", "A3532", "A3533"), "AirPods 5", AirPodsArtwork.FOUR,
    capabilities = airPods5Capabilities()
)

class AirPods5Wireless : AirPodsBase(
    listOf("A3439", "A3440", "A3441"), "AirPods 5 (Wireless Charging Case)", AirPodsArtwork.FOUR,
    capabilities = airPods5Capabilities() + SWIPE_FOR_VOLUME
)

class AirPodsPro1 : AirPodsBase(
    listOf("A2084", "A2083"), "AirPods Pro 1", displayName = "AirPods Pro",
    capabilities = setOf(CUSTOM_TRANSPARENCY, LISTENING_MODE)
)

private fun pro2Capabilities() = setOf(CUSTOM_TRANSPARENCY, CUSTOM_EQ, LISTENING_MODE,
    CONVERSATION_AWARENESS, STEM_CONFIG, LOUD_SOUND_REDUCTION, SLEEP_DETECTION, HEARING_AID,
    ADAPTIVE_AUDIO, ADAPTIVE_VOLUME, SWIPE_FOR_VOLUME, HEAD_GESTURES)

class AirPodsPro2Lightning : AirPodsBase(
    listOf("A2931", "A2699", "A2698"), "AirPods Pro 2 with Magsafe Charging Case (Lightning)",
    displayName = "AirPods Pro", capabilities = pro2Capabilities()
)

class AirPodsPro2USBC : AirPodsBase(
    listOf("A3047", "A3048", "A3049"), "AirPods Pro 2 with Magsafe Charging Case (USB-C)",
    displayName = "AirPods Pro", capabilities = pro2Capabilities()
)

class AirPodsPro3 : AirPodsBase(
    listOf("A3063", "A3064", "A3065"), "AirPods Pro 3", displayName = "AirPods Pro",
    capabilities = setOf(CUSTOM_TRANSPARENCY, CUSTOM_EQ, LISTENING_MODE, CONVERSATION_AWARENESS,
        HEAD_GESTURES, STEM_CONFIG, LOUD_SOUND_REDUCTION, PPE, SLEEP_DETECTION, HEARING_AID,
        ADAPTIVE_AUDIO, ADAPTIVE_VOLUME, SWIPE_FOR_VOLUME, HRM)
)

data class AirPodsInstance(
    val name: String,
    val model: AirPodsBase,
    val actualModelNumber: String,
    val serialNumber: String?,
    val leftSerialNumber: String?,
    val rightSerialNumber: String?,
    val version1: String?,
    val version2: String?,
    val version3: String?,
)

object AirPodsModels {
    val models: List<AirPodsBase> = listOf(
        AirPods(),
        AirPods2(),
        AirPods3(),
        AirPods4(),
        AirPods4ANC(),
        AirPods5(),
        AirPods5Wireless(),
        AirPodsPro1(),
        AirPodsPro2Lightning(),
        AirPodsPro2USBC(),
        AirPodsPro3()
    )

    private val byNumber = buildMap {
        for (model in models) for (number in model.modelNumber) putIfAbsent(number, model)
    }

    fun getModelByModelNumber(modelNumber: String): AirPodsBase? = byNumber[modelNumber]
}
