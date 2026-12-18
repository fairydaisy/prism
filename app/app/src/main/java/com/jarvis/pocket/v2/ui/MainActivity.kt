package com.jarvis.pocket.v2.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.jarvis.pocket.v2.ui.theme.JarvisTheme
import com.jarvis.pocket.v2.ui.theme.JarvisV2Theme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JarvisV2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = JarvisTheme.colors.canvas
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Jarvis Pocket V2", color = JarvisTheme.colors.textPrimary)
                    }
                }
            }
        }
    }
}
