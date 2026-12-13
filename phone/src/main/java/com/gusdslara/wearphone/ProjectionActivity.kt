package com.gusdslara.wearphone

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Pede a permissão de captura (modo fluido) e entrega ao ProjectionService. */
class ProjectionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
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
