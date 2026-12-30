package com.abolfazl.onlineradios

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Starts the last radio when a Bluetooth audio device (headphones, speaker, car) connects.
 * Some phones do not let an app start playing from the background; then nothing happens.
 */
class BluetoothReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val app = context.applicationContext
        val prefs = Prefs.of(app)
        if (!prefs.getBoolean(Prefs.BT_AUTOPLAY, false)) return
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return
        val device: BluetoothDevice? = try {
            if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        } catch (e: Exception) {
            null
        }
        if (device == null) return
        try {
            val chosen = prefs.getStringSet(Prefs.BT_DEVICES, emptySet()) ?: emptySet()
            if (chosen.isNotEmpty()) {
                if (device.address !in chosen) return
            } else if (device.bluetoothClass?.majorDeviceClass != BluetoothClass.Device.Major.AUDIO_VIDEO) {
                return
            }
        } catch (e: SecurityException) {
            return
        }
        val last = ResumeState.last(app) ?: return
        val pending = goAsync()
        // A short wait lets the phone finish connecting the audio before the radio starts.
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                val start = Intent(app, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_BT_PLAY)
                    .putExtra(PlaybackService.EXTRA_NAME, last.first)
                    .putExtra(PlaybackService.EXTRA_URL, last.second)
                ContextCompat.startForegroundService(app, start)
            } catch (e: Exception) {
                // Android refused to start the service from the background.
            } finally {
                pending.finish()
            }
        }, 2500)
    }
}
