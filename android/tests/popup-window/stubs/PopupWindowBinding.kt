package me.kavishdevar.librepods.databinding

import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.VideoView
import me.kavishdevar.librepods.R

class PopupWindowBinding private constructor(val root: View) {
    val closeButton = root.findViewById<ImageButton>(R.id.close_button)
    val name = root.findViewById<TextView>(R.id.name)
    val leftBattery = root.findViewById<TextView>(R.id.left_battery)
    val rightBattery = root.findViewById<TextView>(R.id.right_battery)
    val caseBattery = root.findViewById<TextView>(R.id.case_battery)
    val video = root.findViewById<VideoView>(R.id.video)
    val connectionArtwork = root.findViewById<ImageView>(R.id.connection_artwork)

    companion object {
        fun inflate(inflater: LayoutInflater) = PopupWindowBinding(inflater.inflate(R.layout.popup_window, null))
    }
}
