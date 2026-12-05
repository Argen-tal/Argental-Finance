package com.argental.finance.perf.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.argental.finance.MainActivity
import com.argental.finance.ui.theme.ArgentalTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class PerfDeveloperToolsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ArgentalTheme(darkTheme = true) {
                PerfDeveloperToolsScreen(
                    onOpenMainApp = {
                        val intent = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                        startActivity(intent)
                    }
                )
            }
        }
    }
}
