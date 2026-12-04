package com.aura.music.domain.player

import androidx.media3.common.Player
import com.aura.music.data.player.QueueManager

/** Called only after the account epoch changes. Public local playback keeps its existing policy. */
internal fun invalidatePreparedAccountSources(queue: QueueManager, player: Player?) {
    val preparedActive = queue.state.value.currentTrack?.isAutomaticAudioSource == true
    queue.invalidatePlaylistCloudSources()
    if (preparedActive) { player?.stop(); player?.clearMediaItems() }
}
