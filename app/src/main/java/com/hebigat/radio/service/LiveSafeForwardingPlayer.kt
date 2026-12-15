package com.hebigat.radio.service

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * Enforces the AGENTS.md live radio constraint at the MediaSession layer:
 * when the active MediaItem has [EXTRA_IS_LIVE] == true, seeking/scrubbing
 * and skip-next/previous actions are stripped from [Player.Commands] and ignored.
 */
@OptIn(UnstableApi::class)
class LiveSafeForwardingPlayer(
    player: Player
) : ForwardingPlayer(player) {

    fun isCurrentItemLive(): Boolean {
        val extras = currentMediaItem?.mediaMetadata?.extras
        return extras?.getBoolean(EXTRA_IS_LIVE, false) == true
    }

    override fun getAvailableCommands(): Player.Commands {
        return filterCommandsForLive(super.getAvailableCommands(), isCurrentItemLive())
    }

    override fun isCommandAvailable(command: Int): Boolean {
        return availableCommands.contains(command)
    }

    override fun seekTo(positionMs: Long) {
        if (!isCurrentItemLive()) super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (!isCurrentItemLive()) super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekBack() {
        if (!isCurrentItemLive()) super.seekBack()
    }

    override fun seekForward() {
        if (!isCurrentItemLive()) super.seekForward()
    }

    override fun seekToNext() {
        if (!isCurrentItemLive()) super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        if (!isCurrentItemLive()) super.seekToNextMediaItem()
    }

    override fun seekToPrevious() {
        if (!isCurrentItemLive()) super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        if (!isCurrentItemLive()) super.seekToPreviousMediaItem()
    }

    companion object {
        const val EXTRA_IS_LIVE = "com.hebigat.radio.extra.IS_LIVE"
        const val EXTRA_SAMPLE_RATE = "com.hebigat.radio.extra.SAMPLE_RATE"
        const val EXTRA_BIT_DEPTH = "com.hebigat.radio.extra.BIT_DEPTH"
        const val EXTRA_FORMAT_BADGE = "com.hebigat.radio.extra.FORMAT_BADGE"

        val LIVE_DISALLOWED_COMMANDS: IntArray = intArrayOf(
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM
        )

        val LIVE_DISALLOWED_COMMAND_SET: Set<Int> = LIVE_DISALLOWED_COMMANDS.toSet()

        fun filterCommandIdsForLive(commandIds: Set<Int>, isLive: Boolean): Set<Int> {
            return if (isLive) commandIds - LIVE_DISALLOWED_COMMAND_SET else commandIds
        }

        fun filterCommandsForLive(commands: Player.Commands, isLive: Boolean): Player.Commands {
            if (!isLive) return commands
            return commands.buildUpon()
                .removeAll(*LIVE_DISALLOWED_COMMANDS)
                .build()
        }
    }
}
