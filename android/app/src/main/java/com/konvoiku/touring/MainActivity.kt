package com.konvoiku.touring

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.konvoiku.touring.data.FirestoreConvoyRepository
import com.konvoiku.touring.ui.navigation.ConvoyNavGraph
import com.konvoiku.touring.ui.theme.KonvoiKuTheme
import com.konvoiku.touring.viewmodel.ConvoyViewModel
import org.osmdroid.config.Configuration
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var convoyViewModel: ConvoyViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirestoreConvoyRepository.init(applicationContext)
        convoyViewModel = ViewModelProvider(this)[ConvoyViewModel::class.java]
        convoyViewModel.handleIncomingIntent(intent)

        val osmBaseDir = File(cacheDir, "osmdroid").apply { mkdirs() }
        val osmTileDir = File(osmBaseDir, "tiles").apply { mkdirs() }
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid_prefs", MODE_PRIVATE))
            osmdroidBasePath = osmBaseDir
            osmdroidTileCache = osmTileDir
            userAgentValue = "SafarTracking/1.0 ($packageName)"
        }
        enableEdgeToEdge()
        setContent {
            KonvoiKuTheme {
                ConvoyNavGraph(viewModel = convoyViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::convoyViewModel.isInitialized) {
            convoyViewModel.handleIncomingIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::convoyViewModel.isInitialized) {
            convoyViewModel.onAppForegrounded()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::convoyViewModel.isInitialized) {
            convoyViewModel.onAppBackgrounded()
        }
    }
}

