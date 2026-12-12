package io.saier.overtone.wear.protocol

/**
 * Shared Wearable Data Layer paths, data keys, and capabilities used by both the phone app
 * (`:app` gms flavor) and the Wear OS companion app (`:wear`).
 */
object WearProtocolPaths {
    const val CAPABILITY_PHONE_APP = "overtone_phone_companion"
    const val CAPABILITY_WEAR_APP = "overtone_wear_companion"

    // DataClient items (persistent synced state)
    const val DATA_PLAYBACK_STATE = "/overtone/state/playback"
    const val DATA_PLAYBACK_ARTWORK = "/overtone/state/artwork"
    const val DATA_VOLUME_STATE = "/overtone/state/volume"
    const val DATA_HOME_SNAPSHOT = "/overtone/state/home"
    const val DATA_LIBRARY_SNAPSHOT = "/overtone/state/library"
    const val DATA_CATALOG_SNAPSHOT = "/overtone/state/catalog"

    // DataMap keys
    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_ARTWORK_ASSET = "artwork_asset"
    const val KEY_ARTWORK_KEY = "artwork_key"
    const val KEY_UPDATED_AT = "updated_at"

    // MessageClient commands (Watch -> Phone)
    const val CMD_SYNC_ALL = "/overtone/cmd/sync_all"
    const val CMD_PLAYBACK = "/overtone/cmd/playback"
    const val CMD_VOLUME_STEP = "/overtone/cmd/volume_step"
    const val CMD_QUICK_FAVORITE = "/overtone/cmd/quick_favorite"
    const val CMD_GET_PLAYLIST_PICKER = "/overtone/cmd/playlist_picker/get"
    const val CMD_APPLY_SAVE_SELECTION = "/overtone/cmd/playlist_picker/apply"
    const val CMD_GET_COLLECTION_TRACKS = "/overtone/cmd/browse/collection_tracks"
    const val CMD_PLAY_ITEM = "/overtone/cmd/browse/play_item"
    const val CMD_SET_QUALITY = "/overtone/cmd/set_quality"

    // MessageClient replies (Phone -> Watch)
    const val REPLY_PLAYLIST_PICKER = "/overtone/reply/playlist_picker"
    const val REPLY_COLLECTION_TRACKS = "/overtone/reply/collection_tracks"
    const val REPLY_FEEDBACK = "/overtone/reply/feedback"
    const val CMD_AUTO_LAUNCH = "/overtone/cmd/auto_launch"
}
