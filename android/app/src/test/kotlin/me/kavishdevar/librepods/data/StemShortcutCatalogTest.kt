package me.kavishdevar.librepods.data

import org.junit.Assert.*
import org.junit.Test

class StemShortcutCatalogTest {
    private val music = StemShortcutOption(StemShortcutTarget.App("org.demo.music"), "Música", "org.demo.music")
    private val maps = StemShortcutOption(StemShortcutTarget.App("org.demo.maps"), "地图", "org.demo.maps")
    private val kana = StemShortcutOption(StemShortcutTarget.App("org.sample.kana"), "かんじ", "org.sample.kana")
    private val camera = StemShortcutOption(
        StemShortcutTarget.SystemAction(SupportedStemShortcut.CAMERA), "Camera", "Android action"
    )
    private val index = StemShortcutCatalog(listOf(camera, music, maps, kana))

    @Test fun multiWordSearchMatchesLabelPackageAndActionWithNoLocaleDependency() {
        assertEquals(listOf(music), index.filter(" musICA   DEMo.M ", null))
        assertEquals(listOf(music), index.filter("MU\u0301SIC", null))
        assertEquals(listOf(maps), index.filter("地图\tＭＡＰＳ", null))
        assertEquals(listOf(camera), index.filter("ACTION cam", maps.target))
        assertEquals(listOf(kana), index.filter("かん", null))
        assertTrue(index.filter("がん", null).isEmpty())
    }

    @Test fun selectedOptionIsFirstOnlyWhenItMatches() {
        assertEquals(listOf(maps, camera, music, kana), index.filter("   ", maps.target))
        assertEquals(listOf(maps, music), index.filter("demo", maps.target))
        assertEquals(listOf(music), index.filter("music", maps.target))
        assertEquals(listOf(camera, music, maps, kana), index.filter("", null))
    }
}
