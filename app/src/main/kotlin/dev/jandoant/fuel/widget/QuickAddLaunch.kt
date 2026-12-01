package dev.jandoant.fuel.widget

import android.content.Context
import android.content.Intent
import dev.jandoant.fuel.MainActivity

/**
 * What the home screen widget asks the app to open: Add food for today, optionally starting voice entry or with one
 * food's portion sheet already open. Nothing is logged without the usual confirm step in the app.
 *
 * [slotId] null = pick the slot by time of day when the app opens.
 */
data class QuickAddLaunch(val slotId: String?, val voice: Boolean = false, val foodId: String = "") {

    fun intent(context: Context): Intent = Intent(context, MainActivity::class.java)
        .setAction(ACTION)
        // Reuse the running activity (onNewIntent) instead of stacking a second one.
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(EXTRA_SLOT, slotId)
        .putExtra(EXTRA_VOICE, voice)
        .putExtra(EXTRA_FOOD, foodId)

    companion object {
        const val ACTION = "dev.jandoant.fuel.action.QUICK_ADD"
        private const val EXTRA_SLOT = "slot"
        private const val EXTRA_VOICE = "voice"
        private const val EXTRA_FOOD = "food"

        fun from(intent: Intent?): QuickAddLaunch? {
            if (intent?.action != ACTION) return null
            return QuickAddLaunch(
                slotId = intent.getStringExtra(EXTRA_SLOT),
                voice = intent.getBooleanExtra(EXTRA_VOICE, false),
                foodId = intent.getStringExtra(EXTRA_FOOD).orEmpty(),
            )
        }
    }
}
