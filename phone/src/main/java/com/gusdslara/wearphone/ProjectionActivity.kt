package com.gusdslara.wearphone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle

/** Pede a permissão de captura (modo fluido) e entrega ao ProjectionService. */
class ProjectionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        // A notificação do modo fluido é o único uso da permissão, então ela só é pedida aqui.
        val ask = Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (ask) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ) else askCapture()
    }

    /** Com ou sem notificação, o modo fluido funciona. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) = askCapture()

    private fun askCapture() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ)
    }

    @Deprecated("API antiga, suficiente aqui")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ && resultCode == RESULT_OK && data != null) {
            startForegroundService(
                Intent(this, ProjectionService::class.java)
                    .putExtra(ProjectionService.EXTRA_CODE, resultCode)
                    .putExtra(ProjectionService.EXTRA_DATA, data),
            )
        } else {
            WearPhoneService.instance?.broadcastToast("Modo fluido não autorizado")
        }
        finish()
    }

    companion object { private const val REQ = 41 }
}
