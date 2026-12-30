package dev.tidal

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.*

class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 0)
        startService(Intent(this, PlaybackService::class.java))
        val id = EditText(this).apply { hint = "Tidal track ID" }
        val play = Button(this).apply {
            text = "Play Track"
            setOnClickListener {
                startService(Intent(context, PlaybackService::class.java).putExtra("track", id.text.toString().trim()))
            }
        }
        val shuffleAll = Button(this).apply {
            text = "Shuffle All"
            setOnClickListener {
                startService(Intent(context, PlaybackService::class.java).putExtra("shuffleAll", ""))
            }
        }
        val playPause = Button(this).apply {
            text = "Play / Pause"
            setOnClickListener {
                startService(Intent(context, PlaybackService::class.java).putExtra("playPause", true))
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(id)
            addView(play)
            addView(shuffleAll)
            // Takes up the leftover space.
            addView(android.view.View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(playPause, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
    }
}
