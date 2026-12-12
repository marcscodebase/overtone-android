package com.musicplayer.wear

import android.util.Log
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import dagger.hilt.android.AndroidEntryPoint
import io.saier.overtone.wear.protocol.WearApplySaveSelectionCommand
import io.saier.overtone.wear.protocol.WearCollectionTracksRequest
import io.saier.overtone.wear.protocol.WearFeedbackMessage
import io.saier.overtone.wear.protocol.WearPlayItemCommand
import io.saier.overtone.wear.protocol.WearPlaybackCommand
import io.saier.overtone.wear.protocol.WearPlaylistPickerRequest
import io.saier.overtone.wear.protocol.WearProtocolJson
import io.saier.overtone.wear.protocol.WearProtocolPaths
import io.saier.overtone.wear.protocol.WearQuickFavoriteCommand
import io.saier.overtone.wear.protocol.WearSetQualityCommand
import io.saier.overtone.wear.protocol.WearVolumeStepCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

@AndroidEntryPoint
class OvertoneWearableListenerService : WearableListenerService() {

    @Inject
    lateinit var commandProcessor: WearCommandProcessor

    @Inject
    lateinit var wearSyncController: WearSyncController

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val sourceNodeId = messageEvent.sourceNodeId
        val path = messageEvent.path
        val payload = messageEvent.data

        serviceScope.launch {
            runCatching {
                when (path) {
                    WearProtocolPaths.CMD_SYNC_ALL -> {
                        wearSyncController.syncAllNow()
                    }

                    WearProtocolPaths.CMD_PLAYBACK -> {
                        val cmd = WearProtocolJson.decodeBytesOrNull<WearPlaybackCommand>(payload)
                            ?: return@launch
                        commandProcessor.handlePlaybackCommand(cmd)
                    }

                    WearProtocolPaths.CMD_VOLUME_STEP -> {
                        val cmd = WearProtocolJson.decodeBytesOrNull<WearVolumeStepCommand>(payload)
                            ?: return@launch
                        commandProcessor.handleVolumeStep(cmd)
                        wearSyncController.syncAllNow()
                    }

                    WearProtocolPaths.CMD_QUICK_FAVORITE -> {
                        val cmd = WearProtocolJson.decodeBytesOrNull<WearQuickFavoriteCommand>(payload)
                            ?: WearQuickFavoriteCommand("")
                        val feedback = commandProcessor.handleQuickFavorite(cmd)
                        sendReply(sourceNodeId, WearProtocolPaths.REPLY_FEEDBACK, feedback)
                    }

                    WearProtocolPaths.CMD_GET_PLAYLIST_PICKER -> {
                        val req = WearProtocolJson.decodeBytesOrNull<WearPlaylistPickerRequest>(payload)
                            ?: return@launch
                        val snapshot = commandProcessor.buildPlaylistPickerSnapshot(req)
                        if (snapshot != null) {
                            sendReply(sourceNodeId, WearProtocolPaths.REPLY_PLAYLIST_PICKER, snapshot)
                        } else {
                            sendReply(
                                sourceNodeId,
                                WearProtocolPaths.REPLY_FEEDBACK,
                                WearFeedbackMessage("Kein aktiver Song", isError = true),
                            )
                        }
                    }

                    WearProtocolPaths.CMD_APPLY_SAVE_SELECTION -> {
                        val cmd = WearProtocolJson.decodeBytesOrNull<WearApplySaveSelectionCommand>(payload)
                            ?: return@launch
                        val feedback = commandProcessor.handleApplySaveSelection(cmd)
                        sendReply(sourceNodeId, WearProtocolPaths.REPLY_FEEDBACK, feedback)
                    }

                    WearProtocolPaths.CMD_GET_COLLECTION_TRACKS -> {
                        val req = WearProtocolJson.decodeBytesOrNull<WearCollectionTracksRequest>(payload)
                            ?: return@launch
                        val response = commandProcessor.buildCollectionTracks(req)
                        sendReply(sourceNodeId, WearProtocolPaths.REPLY_COLLECTION_TRACKS, response)
                    }

                    WearProtocolPaths.CMD_PLAY_ITEM -> {
                        val cmd = WearProtocolJson.decodeBytesOrNull<WearPlayItemCommand>(payload)
                            ?: return@launch
                        val feedback = commandProcessor.handlePlayItem(cmd)
                        sendReply(sourceNodeId, WearProtocolPaths.REPLY_FEEDBACK, feedback)
                    }

                    WearProtocolPaths.CMD_SET_QUALITY -> {
                        val cmd = WearProtocolJson.decodeBytesOrNull<WearSetQualityCommand>(payload)
                            ?: return@launch
                        val feedback = commandProcessor.handleSetQuality(cmd)
                        sendReply(sourceNodeId, WearProtocolPaths.REPLY_FEEDBACK, feedback)
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed handling Wear message $path", err)
            }
        }
    }

    private suspend inline fun <reified T> sendReply(nodeId: String, path: String, payload: T) {
        Wearable.getMessageClient(this)
            .sendMessage(nodeId, path, WearProtocolJson.encodeToBytes(payload))
            .await()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OvertoneWearListener"
    }
}
