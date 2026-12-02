package com.dshpet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import com.dshpet.PetApp

/**
 * Restores the pet after a reboot or an app update.
 *
 * The desktop app registers a Run-key entry; Android forbids that kind of silent
 * autostart, so the equivalent is BOOT_COMPLETED plus the user's "autostart"
 * switch. A background start of a foreground service is allowed from
 * BOOT_COMPLETED on API 26+, which is exactly what the pet needs.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as PetApp
        if (!app.config.autostart) return
        // 退出桌宠是用户的明确意图:一旦重启装着这个 App 的手机,桌宠不该自己回来。
        // 掉电/被系统杀掉的恢复不走这里,所以崩溃恢复能力不受影响。
        if (app.config.userQuit) {
            Log.i(TAG, "user quit earlier; not autostarting after $action")
            return
        }
        if (!Settings.canDrawOverlays(context)) {
            Log.i(TAG, "overlay permission missing; not autostarting")
            return
        }
        PetService.start(context)
        Log.i(TAG, "pet restarted after $action")
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
