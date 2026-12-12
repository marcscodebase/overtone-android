package io.saier.overtone.wear.data

import android.content.Intent
import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import io.saier.overtone.wear.WearMainActivity
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearProtocolJson
import io.saier.overtone.wear.protocol.WearProtocolPaths

/**
 * Background WearableListenerService on the watch that:
 * 1. Keeps the Wear OS `OngoingActivity` in sync even when the watch app isn't in the foreground.
 * 2. Automatically launches `WearMainActivity` when the paired phone begins Overtone playback.
 */
class OvertoneWatchListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WearProtocolPaths.CMD_AUTO_LAUNCH) {
            val state = WearProtocolJson.decodeBytesOrNull<WearPlaybackState>(messageEvent.data)
            if (state != null) {
                WearOngoingActivityController.updateForPlayback(applicationContext, state)
            }
            launchWatchCompanionIfAllowed()
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED &&
                event.dataItem.uri.path == WearProtocolPaths.DATA_PLAYBACK_STATE
            ) {
                val raw = DataMapItem.fromDataItem(event.dataItem)
                    .dataMap
                    .getString(WearProtocolPaths.KEY_PAYLOAD_JSON)
                val state = WearProtocolJson.decodeOrNull<WearPlaybackState>(raw) ?: continue
                WearOngoingActivityController.updateForPlayback(applicationContext, state)
            }
        }
    }

    private fun launchWatchCompanionIfAllowed() {
        if (WearMainActivity.isActivityInForeground) return
        runCatching {
            val intent = Intent(applicationContext, WearMainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            }
            startActivity(intent)
        }.onFailure { err ->
            Log.d(TAG, "Auto-launch deferred to OngoingActivity: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "OvertoneWatchListener"
    }
}
