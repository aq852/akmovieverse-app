package com.akmovieverse.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.widget.Toast
import androidx.biometric.BiometricManager
import com.akmovieverse.app.BuildConfig
import com.akmovieverse.app.R
import com.akmovieverse.app.databinding.BottomSheetMenuBinding
import com.akmovieverse.app.prefs.AppPreferences
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Native dark Material 3 bottom sheet triggered from the web header menu button.
 */
object MenuBottomSheet {

    fun show(
        context: Context,
        prefs: AppPreferences,
        detectedStreamUrl: String?,
        activeMirror: String?,
        onPlayExternal: (String) -> Unit,
        onCastToTv: () -> Unit,
        onShareMovie: () -> Unit,
        onOpenDownloads: () -> Unit,
        onDesktopModeChanged: (Boolean) -> Unit,
        onSwitchMirror: () -> Unit,
        onClearCache: () -> Unit,
        onCheckUpdates: () -> Unit,
        onJoinTelegram: () -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val binding = BottomSheetMenuBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        val mirrorHost = activeMirror?.removePrefix("https://")?.removePrefix("http://") ?: "auto"
        binding.menuVersionSubtitle.text = "v${BuildConfig.VERSION_NAME} · Server: $mirrorHost"

        binding.btnExternalPlayer.isEnabled = !detectedStreamUrl.isNullOrBlank()
        binding.btnExternalPlayer.alpha = if (detectedStreamUrl.isNullOrBlank()) 0.5f else 1.0f
        binding.btnExternalPlayer.text = if (detectedStreamUrl.isNullOrBlank()) {
            context.getString(R.string.menu_external_player_none)
        } else {
            context.getString(R.string.menu_external_player)
        }
        binding.btnExternalPlayer.setOnClickListener {
            detectedStreamUrl?.let { url ->
                dialog.dismiss()
                onPlayExternal(url)
            }
        }

        binding.btnCastTv.setOnClickListener {
            dialog.dismiss()
            onCastToTv()
        }

        binding.btnShareMovie.setOnClickListener {
            dialog.dismiss()
            onShareMovie()
        }

        binding.btnDownloads.setOnClickListener {
            dialog.dismiss()
            onOpenDownloads()
        }

        binding.switchPip.isChecked = prefs.pipEnabled
        binding.switchPip.setOnCheckedChangeListener { _, isChecked ->
            prefs.pipEnabled = isChecked
        }

        binding.switchAdShield.isChecked = prefs.adShieldEnabled
        binding.switchAdShield.setOnCheckedChangeListener { _, isChecked ->
            prefs.adShieldEnabled = isChecked
        }

        binding.switchDoh.isChecked = prefs.dohEnabled
        binding.switchDoh.setOnCheckedChangeListener { _, isChecked ->
            prefs.dohEnabled = isChecked
        }

        binding.switchAppLock.isChecked = prefs.appLockEnabled
        binding.switchAppLock.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isChecked) {
                val bm = BiometricManager.from(context)
                val canAuth = bm.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
                    buttonView.isChecked = false
                    Toast.makeText(context, R.string.biometric_unavailable, Toast.LENGTH_LONG).show()
                    return@setOnCheckedChangeListener
                }
            }
            prefs.appLockEnabled = isChecked
        }

        binding.switchDesktopMode.isChecked = prefs.desktopModeEnabled
        binding.switchDesktopMode.setOnCheckedChangeListener { _, isChecked ->
            prefs.desktopModeEnabled = isChecked
            onDesktopModeChanged(isChecked)
        }

        binding.btnSwitchMirror.setOnClickListener {
            dialog.dismiss()
            onSwitchMirror()
        }

        binding.btnClearCache.setOnClickListener {
            dialog.dismiss()
            onClearCache()
        }

        binding.btnCheckUpdates.setOnClickListener {
            dialog.dismiss()
            onCheckUpdates()
        }

        binding.btnJoinTelegram.setOnClickListener {
            dialog.dismiss()
            onJoinTelegram()
        }

        dialog.show()
    }
}
