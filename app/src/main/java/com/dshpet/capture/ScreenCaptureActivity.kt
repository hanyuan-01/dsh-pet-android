package com.dshpet.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.Window

/**
 * Transparent trampoline activity that asks for the screen-capture consent.
 *
 * MediaProjection requires a user-confirmed token from an Activity; the service
 * cannot request it on its own. Result goes to [ScreenCaptureService].
 */
class ScreenCaptureActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the trampoline invisible; the system consent dialog covers it.
        window.setBackgroundDrawableResource(android.R.color.transparent)
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ && resultCode == Activity.RESULT_OK && data != null) {
            ScreenCaptureService.setProjectionData(resultCode, data)
            ScreenCaptureService.start(this)
        }
        finish()
    }

    companion object {
        private const val REQ = 8801

        fun request(ctx: Context) {
            ctx.startActivity(
                Intent(ctx, ScreenCaptureActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }

        fun hasProjection(): Boolean = ScreenCaptureService.hasProjection()
    }
}
