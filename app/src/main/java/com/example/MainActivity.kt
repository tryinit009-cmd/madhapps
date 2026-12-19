package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.ui.WebAppScreen
import com.example.ui.theme.WebAppTheme

class MainActivity : ComponentActivity() {
  private val runtimePermissionsLauncher =
    registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
      // Status izin akan dicek ulang saat WebView memanggil callback kamera/lokasi.
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    requestCameraAndLocationPermissionsIfNeeded()
    setContent {
      WebAppTheme {
        WebAppScreen()
      }
    }
  }

  private fun requestCameraAndLocationPermissionsIfNeeded() {
    val requiredPermissions =
      arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
      )
    val missingPermissions =
      requiredPermissions.filter { permission ->
        ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
      }
    if (missingPermissions.isNotEmpty()) {
      runtimePermissionsLauncher.launch(missingPermissions.toTypedArray())
    }
  }
}
