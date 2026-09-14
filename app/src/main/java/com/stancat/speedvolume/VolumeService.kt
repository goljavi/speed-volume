package com.stancat.speedvolume

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat

class VolumeService : Service(), LocationListener {

    companion object {
        const val ACTION_SPEED_UPDATE = "com.stancat.speedvolume.SPEED_UPDATE"
        const val EXTRA_SPEED = "extra_speed"
        const val EXTRA_VOLUME_RATIO = "extra_volume_ratio"
        var isServiceRunning = false
    }

    private lateinit var locationManager: LocationManager
    private lateinit var audioManager: AudioManager
    private lateinit var prefs: SharedPreferences

    private var equalizer: Equalizer? = null

    // Config
    private var highSpeed = 12.0f
    private var lowSpeed = 2.0f
    private var highVolume = 1.0f
    private var lowVolume = 0.2f
    private var enableLpf = false

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        prefs = getSharedPreferences("SpeedVolumeConfig", MODE_PRIVATE)

        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isServiceRunning = true
        loadConfig()

        val notification = createNotification("Monitoring speed...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
             startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(1, notification)
        }

        requestLocationUpdates()

        return START_STICKY
    }

    private fun loadConfig() {
        highSpeed = prefs.getFloat("HIGH_SPEED", 12.0f)
        lowSpeed = prefs.getFloat("LOW_SPEED", 2.0f)
        highVolume = prefs.getFloat("HIGH_VOLUME", 1.0f)
        lowVolume = prefs.getFloat("LOW_VOLUME", 0.2f)
        enableLpf = prefs.getBoolean("ENABLE_LPF", false)
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        }
    }

    override fun onLocationChanged(location: Location) {
        if (location.hasSpeed()) {
            val speedKmh = location.speed * 3.6f // m/s to km/h
            updateVolume(speedKmh)
            updateNotification("Speed: %.1f km/h".format(speedKmh))
        }
    }

    private fun updateVolume(speed: Float) {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

        val ratio = if (speed >= highSpeed) {
            1.0f
        } else if (speed <= lowSpeed) {
            0.0f
        } else {
            (speed - lowSpeed) / (highSpeed - lowSpeed)
        }

        val targetVolRatio = lowVolume + (ratio * (highVolume - lowVolume))
        val targetIndex = (targetVolRatio * maxVol).toInt()

        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)

        handleLpf(targetVolRatio)

        val updateIntent = Intent(ACTION_SPEED_UPDATE).apply {
            putExtra(EXTRA_SPEED, speed)
            putExtra(EXTRA_VOLUME_RATIO, targetVolRatio)
        }
        sendBroadcast(updateIntent)
    }

    private fun handleLpf(currentVolRatio: Float) {
        if (!enableLpf) {
            releaseEqualizer()
            return
        }

        try {
            if (equalizer == null) {
                equalizer = Equalizer(0, 0)
                equalizer?.enabled = true
            }

            val rangeRatio = (currentVolRatio - lowVolume) / (highVolume - lowVolume).let { if (it == 0f) 1f else it }

            val bands = equalizer?.numberOfBands ?: 0
            val minEQ = equalizer?.bandLevelRange?.get(0) ?: -1500

            for (i in 0 until bands) {
                val centerFreq = equalizer?.getCenterFreq(i.toShort()) ?: 0
                if (centerFreq > 1000000) {
                    val cut = (minEQ * (1.0f - rangeRatio)).toInt().toShort()
                    equalizer?.setBandLevel(i.toShort(), cut)
                } else {
                    equalizer?.setBandLevel(i.toShort(), 0)
                }
            }
        } catch (e: Exception) {
            Log.e("VolumeService", "Error setting EQ", e)
        }
    }

    private fun releaseEqualizer() {
        equalizer?.release()
        equalizer = null
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "VolumeServiceChannel",
            "Speed Volume Service",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    private fun createNotification(content: String): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)

        return NotificationCompat.Builder(this, "VolumeServiceChannel")
            .setContentTitle("Service Active")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(content: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(1, createNotification(content))
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        locationManager.removeUpdates(this)
        releaseEqualizer()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
