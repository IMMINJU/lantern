package com.minju.lantern.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.minju.lantern.R
import com.minju.lantern.data.LightRepository
import com.minju.lantern.data.Settings
import com.minju.lantern.ui.ControlActivity
import com.minju.lantern.ui.SetupActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Home screen widget.
 *
 * App widgets are built from [RemoteViews], which has no SeekBar, so brightness here is a
 * read-only bar plus step buttons. Tapping the name opens [ControlActivity] for the
 * full sliders.
 */
class LightWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        render(context, manager, appWidgetIds)
        // A widget added while the screen was off can be showing stale state.
        scope.launch { LightRepository.refresh(context) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action
        if (action !in HANDLED_ACTIONS) return

        val pending = goAsync()
        scope.launch {
            try {
                when (action) {
                    ACTION_TOGGLE -> LightRepository.toggle(context)
                    // Joining keeps the process alive until the coalesced send lands.
                    // Superseded taps have their job cancelled, so they return at once.
                    ACTION_STEP_DOWN -> LightRepository.nudgeBrightness(context, -STEP).join()
                    ACTION_STEP_UP -> LightRepository.nudgeBrightness(context, STEP).join()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "com.minju.lantern.TOGGLE"
        private const val ACTION_STEP_DOWN = "com.minju.lantern.STEP_DOWN"
        private const val ACTION_STEP_UP = "com.minju.lantern.STEP_UP"
        private const val STEP = 10

        private val HANDLED_ACTIONS = setOf(ACTION_TOGGLE, ACTION_STEP_DOWN, ACTION_STEP_UP)

        private val scope = CoroutineScope(Dispatchers.IO)

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LightWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val settings = Settings(context)
            val views = RemoteViews(context.packageName, R.layout.widget_light)

            if (!settings.isConfigured) {
                views.setProgressBar(R.id.brightness_bar, 100, 0, false)
                views.setImageViewResource(R.id.power, R.drawable.ic_bulb_off)
                val setup = activity(context, SetupActivity::class.java)
                views.setOnClickPendingIntent(R.id.power, setup)
                views.setOnClickPendingIntent(R.id.step_down, setup)
                views.setOnClickPendingIntent(R.id.step_up, setup)
                views.setOnClickPendingIntent(R.id.open_app, setup)
                ids.forEach { manager.updateAppWidget(it, views) }
                return
            }

            val on = settings.cachedOn

            views.setImageViewResource(
                R.id.power,
                if (on) R.drawable.ic_bulb_on else R.drawable.ic_bulb_off,
            )
            // The background fill is the brightness readout, and it empties when off.
            views.setProgressBar(
                R.id.brightness_bar,
                100,
                if (on) settings.cachedBrightness else 0,
                false,
            )

            views.setOnClickPendingIntent(R.id.power, broadcast(context, ACTION_TOGGLE, 1))
            views.setOnClickPendingIntent(R.id.step_down, broadcast(context, ACTION_STEP_DOWN, 2))
            views.setOnClickPendingIntent(R.id.step_up, broadcast(context, ACTION_STEP_UP, 3))
            views.setOnClickPendingIntent(
                R.id.open_app,
                activity(context, ControlActivity::class.java),
            )

            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun broadcast(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, LightWidget::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun activity(context: Context, target: Class<*>): PendingIntent {
            val intent = Intent(context, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
