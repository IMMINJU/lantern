package com.minju.lantern.controls

import android.app.PendingIntent
import android.content.Intent
import android.service.controls.Control
import android.service.controls.ControlsProviderService
import android.service.controls.DeviceTypes
import android.service.controls.actions.BooleanAction
import android.service.controls.actions.ControlAction
import android.service.controls.actions.FloatAction
import android.service.controls.templates.ControlButton
import android.service.controls.templates.RangeTemplate
import android.service.controls.templates.ToggleRangeTemplate
import com.minju.lantern.R
import com.minju.lantern.data.LightRepository
import com.minju.lantern.data.Settings
import com.minju.lantern.ui.ControlActivity
import java.util.concurrent.Flow
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Exposes the bulb to Android's Device Controls.
 *
 * This is where the real brightness slider lives: [ToggleRangeTemplate] makes the Quick
 * Settings tile respond to a horizontal drag, which app widgets cannot do.
 */
class LightControlsService : ControlsProviderService() {

    private val scope = CoroutineScope(Dispatchers.IO)
    private var publisher: SimplePublisher<Control>? = null

    override fun createPublisherForAllAvailable(): Flow.Publisher<Control> {
        val available = SimplePublisher<Control>()
        val settings = Settings(this)
        available.send(
            Control.StatelessBuilder(CONTROL_ID, appIntent())
                .setTitle(settings.cachedName)
                .setSubtitle(getString(R.string.control_subtitle))
                .setDeviceType(DeviceTypes.TYPE_LIGHT)
                .build()
        )
        available.complete()
        return available
    }

    override fun createPublisherFor(controlIds: List<String>): Flow.Publisher<Control> {
        val stateful = SimplePublisher<Control>()
        publisher = stateful
        if (CONTROL_ID in controlIds) {
            // Draw from cache first so the tile appears without waiting on the network.
            stateful.send(buildControl())
            scope.launch {
                LightRepository.refresh(this@LightControlsService)
                stateful.send(buildControl())
            }
        }
        return stateful
    }

    override fun performControlAction(
        controlId: String,
        action: ControlAction,
        consumer: Consumer<Int>,
    ) {
        if (controlId != CONTROL_ID) {
            consumer.accept(ControlAction.RESPONSE_FAIL)
            return
        }
        consumer.accept(ControlAction.RESPONSE_OK)

        scope.launch {
            when (action) {
                is BooleanAction -> LightRepository.setPower(this@LightControlsService, action.newState)
                is FloatAction ->
                    LightRepository.setBrightness(this@LightControlsService, action.newValue.toInt())
                else -> Unit
            }
            publisher?.send(buildControl())
        }
    }

    private fun buildControl(): Control {
        val settings = Settings(this)
        val brightness = settings.cachedBrightness
        val on = settings.cachedOn

        val range = RangeTemplate(
            RANGE_ID,
            /* minValue = */ 1f,
            /* maxValue = */ 100f,
            /* currentValue = */ brightness.toFloat(),
            /* stepValue = */ 1f,
            /* formatString = */ "%.0f%%",
        )
        val button = ControlButton(on, getString(R.string.control_toggle))

        return Control.StatefulBuilder(CONTROL_ID, appIntent())
            .setTitle(settings.cachedName)
            .setSubtitle(getString(R.string.control_subtitle))
            .setDeviceType(DeviceTypes.TYPE_LIGHT)
            .setStatus(if (settings.lastCallFailed) Control.STATUS_ERROR else Control.STATUS_OK)
            .setStatusText(if (on) "$brightness%" else getString(R.string.widget_off))
            .setControlTemplate(ToggleRangeTemplate(TOGGLE_RANGE_ID, button, range))
            .build()
    }

    private fun appIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, ControlActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private companion object {
        const val CONTROL_ID = "tapo-bulb"
        const val RANGE_ID = "tapo-bulb-range"
        const val TOGGLE_RANGE_ID = "tapo-bulb-toggle-range"
    }
}
