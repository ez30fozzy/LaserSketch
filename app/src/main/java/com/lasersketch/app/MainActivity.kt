package com.lasersketch.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.lasersketch.app.ui.MainScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LaserSketchTheme { MainScreen() }
        }
    }
}

private val Colors = darkColorScheme(
    primary = Color(0xFFFFB74D),
    onPrimary = Color(0xFF2A1800),
    secondary = Color(0xFF90CAF9),
    background = Color(0xFF14181D),
    surface = Color(0xFF14181D),
    surfaceVariant = Color(0xFF232A31),
)

@Composable
private fun LaserSketchTheme(content: @Composable () -> Unit) {
    // A dark, neutral workspace suits judging black-and-white artwork; the theme is intentionally fixed.
    MaterialTheme(colorScheme = Colors, content = content)
}
