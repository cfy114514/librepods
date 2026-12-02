package android.content.res
class Resources {
    val displayMetrics = DisplayMetrics()
    companion object { fun getSystem() = Resources() }
}
class DisplayMetrics { var widthPixels = 1080; var heightPixels = 2400; var density = 3f }
