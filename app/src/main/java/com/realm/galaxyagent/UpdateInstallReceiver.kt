package com.realm.galaxyagent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log

/**
 * Receives Android PackageInstaller session results so in-app updates report exact
 * success or failure reasons (like signature conflict) instead of failing silently.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "GalaxyUpdateInstall"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        Log.i(TAG, "PackageInstaller status=$status detail=$detail")

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirm)
                        AgentStateBus.update(
                            status = OverlayStatus.RUNNING,
                            message = "Confirm update in Package Installer..."
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to launch installer confirmation", e)
                        AgentStateBus.update(
                            status = OverlayStatus.ERROR,
                            message = "Could not open Package Installer: ${e.message}"
                        )
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                AgentStateBus.update(
                    status = OverlayStatus.SUCCESS,
                    message = "Update installed successfully!"
                )
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                AgentStateBus.update(
                    status = OverlayStatus.ERROR,
                    message = "Update blocked: signing key differs from installed build. Uninstall once & install this APK; future updates will install in place."
                )
            }
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                AgentStateBus.update(
                    status = OverlayStatus.ERROR,
                    message = "Update incompatible with this device: $detail"
                )
            }
            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                AgentStateBus.update(
                    status = OverlayStatus.ERROR,
                    message = "Not enough storage space to install update."
                )
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                AgentStateBus.update(
                    status = OverlayStatus.WARNING,
                    message = "Update cancelled by user."
                )
            }
            else -> {
                AgentStateBus.update(
                    status = OverlayStatus.ERROR,
                    message = "Update failed (code $status): ${detail.ifBlank { "check permissions or uninstall old differently-signed build" }}"
                )
            }
        }
    }
}
