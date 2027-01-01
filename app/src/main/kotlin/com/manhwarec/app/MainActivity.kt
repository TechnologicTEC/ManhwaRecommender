package com.manhwarec.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.manhwarec.app.ui.AppNav
import com.manhwarec.app.ui.AppTheme
import com.manhwarec.model.SeriesKind

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Every fresh start opens on manhwa, even when the app was still in memory showing manga.
        // A rotation (saved state) and coming back from Home keep whatever was showing.
        if (savedInstanceState == null) graph.prefs.setKind(SeriesKind.MANHWA)
        enableEdgeToEdge()
        setContent { AppTheme { AppNav() } }
    }
}
