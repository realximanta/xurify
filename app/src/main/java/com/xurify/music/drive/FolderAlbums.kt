package com.xurify.music.drive

internal data class FolderAlbum(
    val accountKey: String,
    val folderId: String,
    val name: String,
    val parentPath: String?,
    val tracks: List<DriveTrack>,
)

internal fun folderAlbums(accountKey: String?, tracks: List<DriveTrack>): List<FolderAlbum> {
    if (accountKey == null) return emptyList()
    return tracks.filter { it.accountKey == accountKey && it.folderId != null && it.folderName != null }
        .groupBy { requireNotNull(it.folderId) }
        .map { (id, rows) ->
            val first = rows.first()
            FolderAlbum(accountKey, id, requireNotNull(first.folderName), first.folderParentPath, rows)
        }.sortedWith(compareBy<FolderAlbum> { searchKey(it.name) }.thenBy { it.name }.thenBy { it.folderId })
}

/** Stable display-only ordinal for names whose parent paths are also identical. */
internal fun duplicateAlbumOrdinals(albums: List<FolderAlbum>): Map<String, Int> =
    albums.groupBy { it.name to it.parentPath }.values
        .filter { it.size > 1 }
        .flatMap { group -> group.sortedBy { it.folderId }.mapIndexed { index, album -> album.folderId to index + 1 } }
        .toMap()
