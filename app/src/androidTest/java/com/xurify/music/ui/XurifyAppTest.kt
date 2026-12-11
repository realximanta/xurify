package com.xurify.music.ui

import android.graphics.Bitmap
import java.io.File
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xurify.music.drive.DriveTrack
import com.xurify.music.drive.LibrarySnapshot
import com.xurify.music.drive.LibraryPlaylist
import com.xurify.music.drive.PlaylistTrack
import com.xurify.music.drive.DriveUiState
import com.xurify.music.drive.DriveStatus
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
        compose.onNodeWithText("Connect Google Drive").assertIsDisplayed()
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
    fun playlistNavigationPlaysStoredQueueOrder() {
        val first = DriveTrack("a", "1", "First fixture", "audio/mpeg", null, null)
        val second = first.copy(fileId = "2", title = "Second fixture")
        val library = LibrarySnapshot("a", listOf(first, second),
            playlists = listOf(LibraryPlaylist("a", "p", "Fixture mix")),
            entries = listOf(PlaylistTrack("a", "p", "2", 0), PlaylistTrack("a", "p", "1", 1)))
        var queue = emptyList<String>()
        var chosen = ""
        compose.setContent { XurifyTheme {
            XurifyApp(library = library, drive = DriveUiState(status = DriveStatus.Connected),
                onPlayTracks = { tracks, track -> queue = tracks.map { it.fileId }; chosen = track.fileId })
        } }
        compose.onNodeWithText("Playlists").performClick()
        compose.onNodeWithText("Fixture mix").performClick()
        compose.onNodeWithText("Play all").performClick()
        compose.runOnIdle {
            assertEquals(listOf("2", "1"), queue)
            assertEquals("2", chosen)
        }
    }

    @Test
    fun folderAlbumPlaysOnlySelectedFolder() {
        val first = DriveTrack("a", "1", "First fixture", "audio/mpeg", null, null,
            album = "Unrelated tag", folderId = "a1", folderName = "সুৰ")
        val second = first.copy(fileId = "2", title = "Second fixture")
        val other = first.copy(fileId = "3", title = "Other fixture", folderId = "a2", folderName = "संगीत")
        var queue = emptyList<String>()
        compose.setContent { XurifyTheme {
            LibraryBrowser(LibraryPage.Albums, LibrarySnapshot("a", listOf(first, second, other)),
                DriveUiState(status = DriveStatus.Connected), null,
                { tracks, _ -> queue = tracks.map { it.fileId } }, {}, null, {})
        } }
        compose.onNodeWithText("সুৰ").assertIsDisplayed()
        compose.onNodeWithText("संगीत").assertIsDisplayed()
        captureFixture("albums-list")
        compose.onNodeWithText("সুৰ").performClick()
        compose.onNodeWithText("First fixture").assertIsDisplayed()
        compose.onNodeWithText("Other fixture").assertDoesNotExist()
        captureFixture("album-detail")
        compose.onNodeWithText("Play all").performClick()
        compose.runOnIdle { assertEquals(listOf("1", "2"), queue) }
    }

    // Only the synthetic fixture screen is captured, on the CI emulator.
    private fun captureFixture(name: String) {
        val args = InstrumentationRegistry.getArguments()
        if (args.getString("xurifyCaptureFixtures") != "true") return
        // AGP/UTP provides an app-writable directory and collects it before APK cleanup.
        val directory = File(checkNotNull(args.getString("additionalTestOutputDir")) {
            "Missing AGP additionalTestOutputDir for required fixture capture"
        })
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create fixture output directory" }
        compose.waitForIdle()
        val bitmap = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        val file = File(directory, "$name.png")
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(file.length() > 0) { "Empty synthetic screenshot" }
        } finally { bitmap.recycle() }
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
