using Microsoft.Data.Sqlite;
using Xurify.Core;
using Xunit;

namespace Xurify.Tests;

public sealed class AlbumArtworkLookupTests : IDisposable
{
    readonly string dir = Path.Combine(Path.GetTempPath(), "xurify-album-covers-" + Guid.NewGuid());
    readonly Library library;
    static readonly byte[] Png = Convert.FromBase64String(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNYpfQOAAM0Abt0RAE+AAAAAElFTkSuQmCC");

    public AlbumArtworkLookupTests()
    {
        Directory.CreateDirectory(dir);
        library = new Library(Path.Combine(dir, "library.db"));
    }

    static Track TrackAt(string id, string folder) =>
        new(id, id + ".mp3", folder, "Shared name", "1", 100, "audio/mpeg");

    [Fact] public void LooksPastFirstThreeAndKeepsBulkReadBlobFree()
    {
        var tracks = Enumerable.Range(1, 5).Select(i => TrackAt(i.ToString(), "A")).ToArray();
        library.Replace("account", new("root", "Music"), tracks);
        library.SaveMetadata("account", tracks[0], new("Title", null, "Tag album", []));
        library.SaveMetadata("account", tracks[3], new(null, null, "Another tag", Png));
        library.SaveMetadata("account", tracks[4], new(null, null, "Tag album", [9]));
        Assert.Equal(Png, library.AlbumArtwork("account", "A"));
        Assert.All(library.MetadataFor("account").Values, m => Assert.Null(m.Artwork));
    }

    [Fact] public void DuplicateAlbumNamesAndTrackIdsDoNotShareCovers()
    {
        var a = TrackAt("track", "Folder");
        var b = TrackAt("other", "folder");
        library.Replace("one", new("root", "Music"), [a, b]);
        library.Replace("two", new("root", "Music"), [a]);
        library.SaveMetadata("one", a, new(null, null, null, Png));
        library.SaveMetadata("two", a, new(null, null, null, [42]));
        Assert.Null(library.AlbumArtwork("one", b.FolderId));
        Assert.Equal(Png, library.AlbumArtwork("one", a.FolderId));
        Assert.Equal(new byte[] {42}, library.AlbumArtwork("two", a.FolderId));
        Assert.Null(library.AlbumArtwork("unknown", a.FolderId));
    }

    [Fact] public void UpdatedLocalTrackIgnoresPreviousRevisionsArt()
    {
        var old = TrackAt("track", "folder");
        library.Import(old);
        library.SaveMetadata("local", old, new(null, null, null, Png));
        library.Import(old with { Revision = "2" });
        Assert.Null(library.AlbumArtwork("local", old.FolderId));
    }

    [Fact] public void OversizedStoredBlobIsSkippedBeforeDataIsReturned()
    {
        var first = TrackAt("a", "folder");
        var second = TrackAt("b", "folder");
        library.Replace("one", new("root", "Music"), [first, second]);
        library.SaveMetadata("one", first, new(null, null, null, Png));
        library.SaveMetadata("one", second, new(null, null, null, [7]));
        using (var connection = new SqliteConnection(new SqliteConnectionStringBuilder
               { DataSource = Path.Combine(dir, "library.db"), Pooling = false }.ToString()))
        {
            connection.Open();
            using var command = connection.CreateCommand();
            command.CommandText = "UPDATE metadata SET art=zeroblob(2097153) WHERE account='one' AND id='a'";
            command.ExecuteNonQuery();
        }
        Assert.Equal(new byte[] {7}, library.AlbumArtwork("one", "folder"));
    }

    public void Dispose()
    {
        using var connection = new SqliteConnection(new SqliteConnectionStringBuilder
        {
            DataSource = Path.Combine(dir, "library.db"), ForeignKeys = true
        }.ToString());
        SqliteConnection.ClearPool(connection);
        Directory.Delete(dir, true);
    }
}
