package com.lion.ossdiscovery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lion.ossdiscovery.ui.OssDiscoveryApp
import com.lion.ossdiscovery.ui.theme.OssDiscoveryTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OssDiscoveryTheme {
                OssDiscoveryApp()
            }
        }
    }
}
