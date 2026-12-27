package com.rnote.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import com.rnote.android.canvas.CanvasView
import com.rnote.android.canvas.Editor

class MainActivity : ComponentActivity() {
    lateinit var canvas: CanvasView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        canvas = CanvasView(this)
        canvas.editor = Editor(this)
        setContentView(canvas)
    }

    override fun onDestroy() {
        canvas.editor?.close()
        super.onDestroy()
    }
}
