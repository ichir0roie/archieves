package io.github.ichir0roie.archieves

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.StartScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ArchievesTheme {
                StartScreen()
            }
        }
    }
}
