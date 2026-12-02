package com.dshpet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Internal control surface for the pet.
 *
 * Two kinds of traffic land here:
 *
 *  - the service's own lifecycle actions ([PetService.ACTION_STOP] and friends),
 *    relayed straight through, and
 *  - one menu action by id ([PetService.ACTION_MENU] + [PetService.EXTRA_ID]),
 *    which is how the notification, the settings screen and an outside driver
 *    reach a feature without long-pressing a pet that keeps walking and then
 *    scrolling a panel taller than the screen.
 *
 * The receiver is exported because `adb` and system components must reach it, but
 * it is gated on `android.permission.DUMP`, which only the shell and the system
 * hold — no ordinary third-party app can drive the pet through this door.
 */
class PetActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == PetService.ACTION_MENU) {
            val id = intent.getStringExtra(PetService.EXTRA_ID) ?: return
            PetService.runAction(ctx, id)
            return
        }
        if (action == PetService.ACTION_PLAY_CLIP) {
            val clip = intent.getStringExtra(PetService.EXTRA_CLIP) ?: return
            val i = android.content.Intent(ctx, PetService::class.java)
                .setAction(PetService.ACTION_PLAY_CLIP)
                .putExtra(PetService.EXTRA_CLIP, clip)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                ctx.startForegroundService(i)
            else ctx.startService(i)
            return
        }
        if (action == PetService.ACTION_SAMPLE_ACTS) {
            val i = android.content.Intent(ctx, PetService::class.java)
                .setAction(PetService.ACTION_SAMPLE_ACTS)
                .putExtra(PetService.EXTRA_COUNT, intent.getIntExtra(PetService.EXTRA_COUNT, 200))
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                ctx.startForegroundService(i)
            else ctx.startService(i)
            return
        }
        if (action == PetService.ACTION_TEST_LIMITER) {
            val i = android.content.Intent(ctx, PetService::class.java)
                .setAction(PetService.ACTION_TEST_LIMITER)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                ctx.startForegroundService(i)
            else ctx.startService(i)
            return
        }
        if (action == PetService.ACTION_TEST_TODO) {
            val i = android.content.Intent(ctx, PetService::class.java)
                .setAction(PetService.ACTION_TEST_TODO)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                ctx.startForegroundService(i)
            else ctx.startService(i)
            return
        }
        if (action == PetService.ACTION_HASH_SCREEN) {
            val i = android.content.Intent(ctx, PetService::class.java)
                .setAction(PetService.ACTION_HASH_SCREEN)
                .putExtra(PetService.EXTRA_CHANGE, intent.getBooleanExtra(PetService.EXTRA_CHANGE, false))
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                ctx.startForegroundService(i)
            else ctx.startService(i)
            return
        }
        // Same trap as the menu path: a broadcast can arrive while the app is in
        // the background, where startService throws. Every lifecycle action is
        // safe to deliver through startForegroundService — ACTION_STOP answers
        // with stopForeground()+stopSelf(), which satisfies the 5 s obligation.
        val i = Intent(ctx, PetService::class.java).setAction(action)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
            ctx.startForegroundService(i)
        else ctx.startService(i)
    }
}
