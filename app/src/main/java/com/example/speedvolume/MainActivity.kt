package com.example.speedvolume

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {

    private lateinit var tvSpeed: TextView
    private lateinit var tvVolumeIndicator: TextView
    private lateinit var pbVolume: ProgressBar
    private lateinit var etHighSpeed: TextInputEditText
    private lateinit var etLowSpeed: TextInputEditText
    private lateinit var sliderHighVolume: Slider
    private lateinit var sliderLowVolume: Slider
    private lateinit var switchLpf: SwitchMaterial
    private lateinit var btnService: Button
    private lateinit var adView: AdView
    
    private var mInterstitialAd: InterstitialAd? = null
    private lateinit var prefs: SharedPreferences

    private val speedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent != null && intent.action == VolumeService.ACTION_SPEED_UPDATE) {
                val speed = intent.getFloatExtra(VolumeService.EXTRA_SPEED, 0.0f)
                val volumeRatio = intent.getFloatExtra(VolumeService.EXTRA_VOLUME_RATIO, 0.0f)
                
                tvSpeed.text = "Current speed: %.1f km/h".format(speed)
                tvVolumeIndicator.text = "Target Volume: %.0f%%".format(volumeRatio * 100)
                pbVolume.progress = (volumeRatio * 100).toInt()
            }
        }
    }

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val fineLocation = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
            if (fineLocation) {
                startVolumeService()
            } else {
                Toast.makeText(this, "Permission required", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Initialize Mobile Ads SDK
        MobileAds.initialize(this) {}

        prefs = getSharedPreferences("SpeedVolumeConfig", Context.MODE_PRIVATE)

        bindViews()
        loadConfig()
        setupListeners()
        loadBannerAd()
        loadInterstitialAd()
    }

    private fun bindViews() {
        tvSpeed = findViewById(R.id.tvSpeed)
        tvVolumeIndicator = findViewById(R.id.tvVolumeIndicator)
        pbVolume = findViewById(R.id.pbVolume)
        etHighSpeed = findViewById(R.id.etHighSpeed)
        etLowSpeed = findViewById(R.id.etLowSpeed)
        sliderHighVolume = findViewById(R.id.sliderHighVolume)
        sliderLowVolume = findViewById(R.id.sliderLowVolume)
        switchLpf = findViewById(R.id.switchLpf)
        btnService = findViewById(R.id.btnService)
        adView = findViewById(R.id.adView)
    }

    private fun loadBannerAd() {
        val adRequest = AdRequest.Builder().build()
        adView.loadAd(adRequest)
    }

    private fun loadInterstitialAd() {
        val adRequest = AdRequest.Builder().build()
        // Real Interstitial Ad Unit ID: ca-app-pub-5883172263863975/5947778822
        InterstitialAd.load(this, "ca-app-pub-5883172263863975/5947778822", adRequest,
            object : InterstitialAdLoadCallback() {
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    mInterstitialAd = null
                }

                override fun onAdLoaded(interstitialAd: InterstitialAd) {
                    mInterstitialAd = interstitialAd
                }
            })
    }

    private fun loadConfig() {
        etHighSpeed.setText(prefs.getFloat("HIGH_SPEED", 12.0f).toString())
        etLowSpeed.setText(prefs.getFloat("LOW_SPEED", 2.0f).toString())
        sliderHighVolume.value = prefs.getFloat("HIGH_VOLUME", 1.0f)
        sliderLowVolume.value = prefs.getFloat("LOW_VOLUME", 0.2f)
        switchLpf.isChecked = prefs.getBoolean("ENABLE_LPF", false)
    }

    private fun saveConfig() {
        val editor = prefs.edit()
        etHighSpeed.text.toString().toFloatOrNull()?.let { editor.putFloat("HIGH_SPEED", it) }
        etLowSpeed.text.toString().toFloatOrNull()?.let { editor.putFloat("LOW_SPEED", it) }
        editor.putFloat("HIGH_VOLUME", sliderHighVolume.value)
        editor.putFloat("LOW_VOLUME", sliderLowVolume.value)
        editor.putBoolean("ENABLE_LPF", switchLpf.isChecked)
        editor.apply()
    }

    private fun setupListeners() {
        btnService.setOnClickListener {
            if (VolumeService.isServiceRunning) {
                showAdAndStopService()
            } else {
                checkPermissionsAndStart()
            }
        }
    }

    private fun showAdAndStopService() {
        if (mInterstitialAd != null) {
            mInterstitialAd?.fullScreenContentCallback = object : com.google.android.gms.ads.FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    // Stop service after ad is dismissed
                    stopVolumeService()
                    loadInterstitialAd() // Load next one
                }

                override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                    stopVolumeService()
                }
            }
            mInterstitialAd?.show(this)
        } else {
            stopVolumeService()
            loadInterstitialAd()
        }
    }
    
    private fun checkPermissionsAndStart() {
        val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            startVolumeService()
        } else {
            requestPermissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun startVolumeService() {
        saveConfig()
        val intent = Intent(this, VolumeService::class.java)
        ContextCompat.startForegroundService(this, intent)
        updateUIState(true)
    }

    private fun stopVolumeService() {
        val intent = Intent(this, VolumeService::class.java)
        stopService(intent)
        updateUIState(false)
        tvSpeed.text = "Current speed: 0.0 km/h"
        tvVolumeIndicator.text = "Target Volume: 0%"
        pbVolume.progress = 0
    }

    private fun updateUIState(isRunning: Boolean) {
        btnService.text = if (isRunning) "Stop Service" else "Start Service"
    }
    
    override fun onResume() {
        super.onResume()
        updateUIState(VolumeService.isServiceRunning)
        val filter = IntentFilter(VolumeService.ACTION_SPEED_UPDATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(speedReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(speedReceiver, filter)
        }
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(speedReceiver)
    }
}
