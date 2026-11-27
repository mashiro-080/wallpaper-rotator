package com.pad8.wallpaper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThemeHolder.load(applicationContext)
        setContent {
            BiZhiTheme(ThemeHolder.accentKey, ThemeHolder.appearance) {
                AppScreen()
            }
        }
    }
}
