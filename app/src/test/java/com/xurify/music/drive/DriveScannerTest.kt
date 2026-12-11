package com.xurify.music.drive

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveScannerTest {
    @Test
    fun walksEveryPageAndNestedFolderWithoutDuplicatingTracksOrFollowingShortcuts() = runBlocking {
        val assamese = file("a", "সুৰ.mp3")
        val hindi = file("b", "संगीत.flac", "application/octet-stream")
        val folder = file("sub", "মোৰ সংগীত", FOLDER_MIME)
        val directory = FakeDirectory(mapOf(
            ("root" to null) to DrivePage(listOf(folder, assamese, file("blocked", "a.mp3", canDownload = false)), "root-2"),
            ("root" to "root-2") to DrivePage(listOf(
                file("shortcut", "fake.mp3", "application/vnd.google-apps.shortcut"),
                file("trash", "old.mp3", trashed = true),
                file("pdf", "fake.mp3", "application/pdf"),
                folder,
            ), null),
            ("sub" to null) to DrivePage(emptyList(), "next"),
            ("sub" to "next") to DrivePage(listOf(hindi, assamese, file("root", "loop", FOLDER_MIME)), null),
        ))
        val result = DriveScanner(directory).scan(DriveFolder("root", "Fixture root"))
        assertEquals(listOf("সুৰ", "संगीत"), result.map { fileTitle(it.name) })
        assertEquals(listOf("root", "sub"), result.map { it.folderId })
        assertEquals(listOf("Fixture root", "মোৰ সংগীত"), result.map { it.folderName })
        assertEquals(listOf(null, "Fixture root"), result.map { it.folderParentPath })
        assertEquals(listOf("root" to null, "root" to "root-2", "sub" to null, "sub" to "next"), directory.calls)
    }

    @Test
    fun listsAllFolderPagesAndRejectsRepeatedPageTokens() = runBlocking {
        val directory = FakeDirectory(mapOf(
            ("root" to null) to DrivePage(listOf(file("a", "সুৰ", FOLDER_MIME), file("track", "a.mp3")), "next"),
            ("root" to "next") to DrivePage(listOf(file("b", "संगीत", FOLDER_MIME)), null),
        ))
        assertEquals(setOf("a", "b"), DriveScanner(directory).folders("root").map { it.id }.toSet())
        assertTrue(directory.foldersOnly.all { it })
        val repeated = FakeDirectory(mapOf(
            ("root" to null) to DrivePage(emptyList(), "again"),
            ("root" to "again") to DrivePage(emptyList(), "again"),
        ))
        val error = runCatching { DriveScanner(repeated).scan(DriveFolder("root", "Fixture root")) }.exceptionOrNull() as DriveFailure
        assertEquals(DriveIssue.InvalidResponse, error.issue)
    }

    @Test
    fun failedPageDoesNotReturnAReplacementAndEmptyFolderDoes() = runBlocking {
        val failed = FakeDirectory(mapOf(("root" to null) to DrivePage(listOf(file("a", "a.mp3")), "missing")))
        assertEquals(
            DriveIssue.Offline,
            (runCatching { DriveScanner(failed).scan(DriveFolder("root", "Fixture root")) }.exceptionOrNull() as DriveFailure).issue,
        )
        assertEquals(emptyList<DriveFile>(), DriveScanner(FakeDirectory(
            mapOf(("root" to null) to DrivePage(emptyList(), null)),
        )).scan(DriveFolder("root", "Fixture root")))
    }

    @Test
    fun verifiedAccountMustMatchBothThePickerAndExistingDriveKey() {
        val identity = DriveIdentity("stable-id", "fixture@example.test")
        assertEquals(identity, identity.verifyAccount("Fixture@example.test", "stable-id"))
        for ((email, key) in listOf("other@example.test" to null, "fixture@example.test" to "stale-id")) {
            val error = runCatching { identity.verifyAccount(email, key) }.exceptionOrNull() as DriveFailure
            assertEquals(DriveIssue.WrongAccount, error.issue)
        }
        assertEquals("[redacted]", DriveToken("not-a-real-token").toString())
    }

    private fun file(
        id: String, name: String, mime: String = "audio/mpeg", canDownload: Boolean = true, trashed: Boolean = false,
    ) = DriveFile(id, name, mime, canDownload, null, null, trashed)

    private class FakeDirectory(private val pages: Map<Pair<String, String?>, DrivePage>) : DriveDirectory {
        val calls = mutableListOf<Pair<String, String?>>()
        val foldersOnly = mutableListOf<Boolean>()
        override suspend fun page(parent: String, next: String?, foldersOnly: Boolean): DrivePage {
            val key = parent to next
            calls.add(key)
            this.foldersOnly.add(foldersOnly)
            return pages[key] ?: throw DriveFailure(DriveIssue.Offline)
        }
    }
}
