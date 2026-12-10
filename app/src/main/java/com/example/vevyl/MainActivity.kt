package com.example.vevyl

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.vevyl.presentation.main.MainScreen
import com.example.vevyl.ui.theme.VevylTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VevylTheme {
                MainScreen()
            }
        }
    }
}
