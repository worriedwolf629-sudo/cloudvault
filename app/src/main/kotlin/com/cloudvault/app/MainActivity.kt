package com.cloudvault.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.ui.navigation.CloudVaultAppScaffold
import com.cloudvault.app.ui.onboarding.OnboardingScreen
import com.cloudvault.app.ui.theme.CloudVaultTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CloudVaultTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Full-bleed cavern-waterfall backdrop behind EVERY screen (loading, onboarding, gallery, dashboard, settings)
                    Image(
                        painter = painterResource(R.drawable.hero_portal),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    val scrimBrush = remember {
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x550F140E),
                                Color(0x3D182618),
                                Color(0x88131912),
                                Color(0xC20E120D),
                            ),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(scrimBrush),
                    )
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        val mainViewModel: MainViewModel = hiltViewModel()
                        val destination by mainViewModel.launchDestination.collectAsStateWithLifecycle()

                        when (destination) {
                            LaunchDestination.Loading -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator()
                                }
                            }
                            LaunchDestination.Onboarding -> OnboardingScreen()
                            LaunchDestination.MainApp -> CloudVaultAppScaffold()
                        }
                    }
                }
            }
        }
    }
}
