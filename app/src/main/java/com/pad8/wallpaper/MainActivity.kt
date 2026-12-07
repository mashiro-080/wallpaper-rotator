package com.pad8.wallpaper

import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    private var calendarOpen by mutableStateOf<CalendarOpenRequest?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        calendarOpen = CalendarLinks.parse(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThemeHolder.load(applicationContext)
        if (savedInstanceState == null) calendarOpen = CalendarLinks.parse(intent)
        setContent {
            BiZhiTheme(ThemeHolder.accentKey, ThemeHolder.appearance) {
                AppScreen(calendarOpen) { calendarOpen = null }
            }
        }
    }
}
