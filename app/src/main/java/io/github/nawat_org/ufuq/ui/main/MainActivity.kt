package io.github.nawat_org.ufuq.ui.main

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

/** The single activity (SPEC §2); screens are Compose destinations in [UfuqApp]. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            UfuqTheme {
                UfuqApp()
            }
        }
    }
}
