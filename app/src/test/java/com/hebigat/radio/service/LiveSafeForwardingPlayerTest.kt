package com.hebigat.radio.service

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSafeForwardingPlayerTest {

    private val allBaseCommands: Set<Int> = setOf(
        Player.COMMAND_PLAY_PAUSE,
        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        Player.COMMAND_SEEK_BACK,
        Player.COMMAND_SEEK_FORWARD,
        Player.COMMAND_SEEK_TO_NEXT,
        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_PREVIOUS,
        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_MEDIA_ITEM
    )

    @Test
    fun liveRadio_stripsSeekAndSkipCommands_keepsPlayPause() {
        val filtered = LiveSafeForwardingPlayer.filterCommandIdsForLive(
            commandIds = allBaseCommands,
            isLive = true
        )

        assertTrue(filtered.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_BACK))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_FORWARD))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
        assertFalse(filtered.contains(Player.COMMAND_SEEK_TO_MEDIA_ITEM))
    }

    @Test
    fun localTrack_preservesSeekAndSkipCommands() {
        val filtered = LiveSafeForwardingPlayer.filterCommandIdsForLive(
            commandIds = allBaseCommands,
            isLive = false
        )

        assertTrue(filtered.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(filtered.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertTrue(filtered.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(filtered.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
    }
}
