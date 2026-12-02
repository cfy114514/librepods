package android.widget
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.view.View
class ImageButton(context: Context) : View(context)
class TextView(context: Context) : View(context) {
    var text: CharSequence = ""
    var textSize = 0f
}
class ImageView(context: Context) : View(context) {
    var imageResource: Int? = null
    fun setImageResource(resource: Int) { imageResource = resource }
}
class VideoView(context: Context) : View(context) {
    var playing = false
    var prepared: ((MediaPlayer) -> Unit)? = null
    var failStart = false
    var stopCalls = 0
    fun setAudioFocusRequest(request: Int) {}
    fun setVideoURI(value: Uri) {}
    fun start() { if (failStart) error("Video preparation failed"); playing = true }
    fun stopPlayback() { stopCalls++; playing = false }
    fun setOnPreparedListener(listener: ((MediaPlayer) -> Unit)?) { prepared = listener }
}
