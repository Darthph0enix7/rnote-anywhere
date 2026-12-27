package com.rnote.android.ui.gallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

/**
 * A debug-only screen that shows the basic parts of the interface in light and
 * dark, so they can be looked at on a screenshot. It is not part of the app.
 */
class RnoteGalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dark = intent.getBooleanExtra("dark", false)
        setContent { RnoteGallery(dark) }
    }
}
