package com.xurify.music.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xurify.music.ui.player.PlaybackPhase
import com.xurify.music.ui.player.PlaybackPosition
import com.xurify.music.ui.player.PlayerAction
import com.xurify.music.ui.player.PlayerState
import com.xurify.music.ui.player.TrackSource
import com.xurify.music.ui.player.TrackSummary
import com.xurify.music.ui.theme.XurifyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class XurifyAppTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun disconnectedHomeOpensDriveInfoAndEmptyCollection() {
        compose.setContent { XurifyTheme { XurifyApp() } }

        compose.onNodeWithText("Your library").assertIsDisplayed()
        compose.onNodeWithText("Tracks you play will appear here.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play").assertDoesNotExist()
        compose.onNodeWithContentDescription("Pause").assertDoesNotExist()
        compose.onNodeWithText("My Google Drive").performClick()
        compose.onNodeWithText("Google Drive connection is not available in this build.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Favourites").performClick()
        compose.onNodeWithText("Songs you favourite will appear here.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Home").performClick()
        compose.onNodeWithText("Your library").assertIsDisplayed()
    }

    @Test
    fun tabNavigationRestoresSearchText() {
        compose.setContent { XurifyTheme { XurifyApp() } }

        compose.onNodeWithContentDescription("Search").performClick().assertIsSelected()
        compose.onNodeWithText("Search your library").performTextInput("সুৰ")
        compose.onNodeWithContentDescription("Library").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithText("সুৰ").assertIsDisplayed()
    }

    @Test
    fun miniPlayerExpandsAndCollapsesWithoutSendingAnotherPlaybackAction() {
        val actions = mutableListOf<PlayerAction>()
        val player = PlayerState(
            track = TrackSummary("test-track", "Fixture title", "Fixture artist", TrackSource.Local),
            phase = PlaybackPhase.Playing,
            position = PlaybackPosition(92, 265),
        )
        compose.setContent { XurifyTheme { XurifyApp(player = player, onPlayerAction = { actions.add(it) }) } }

        compose.onNodeWithText("Fixture title").performClick()
        compose.onNodeWithText("NOW PLAYING").assertIsDisplayed()
        compose.onNodeWithContentDescription("Favourite").performClick()
        compose.onNodeWithContentDescription("Collapse player").performClick()
        compose.onNodeWithText("Your library").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(PlayerAction.ToggleFavourite), actions) }
    }
}
