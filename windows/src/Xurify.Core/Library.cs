using Microsoft.Data.Sqlite;
namespace Xurify.Core;
public sealed class Library
{
    const int MaxArtworkBytes = 2 * 1024 * 1024;
    readonly string connection;
    public Library(string path){connection=new SqliteConnectionStringBuilder{DataSource=path,ForeignKeys=true}.ToString();using var db=Open();using var command=db.CreateCommand();command.CommandText="PRAGMA user_version";var version=Convert.ToInt32(command.ExecuteScalar());if(version>2)throw new InvalidOperationException("Library belongs to a newer Xurify version.");if(version==0){using var tx=db.BeginTransaction();command.Transaction=tx;command.CommandText="""
CREATE TABLE IF NOT EXISTS roots(account TEXT PRIMARY KEY,id TEXT NOT NULL,name TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS tracks(account TEXT NOT NULL,id TEXT NOT NULL,name TEXT NOT NULL,folder TEXT NOT NULL,album TEXT NOT NULL,revision TEXT NOT NULL,size INTEGER NOT NULL,mime TEXT NOT NULL,local TEXT,md5 TEXT,PRIMARY KEY(account,id));
CREATE TABLE IF NOT EXISTS favourites(account TEXT NOT NULL,id TEXT NOT NULL,PRIMARY KEY(account,id));
CREATE TABLE IF NOT EXISTS playlists(account TEXT NOT NULL,id TEXT NOT NULL,name TEXT NOT NULL,PRIMARY KEY(account,id));
CREATE TABLE IF NOT EXISTS members(account TEXT NOT NULL,playlist TEXT NOT NULL,track TEXT NOT NULL,position INTEGER NOT NULL,PRIMARY KEY(account,playlist,track),FOREIGN KEY(account,playlist) REFERENCES playlists(account,id) ON DELETE CASCADE);
CREATE TABLE IF NOT EXISTS history(account TEXT NOT NULL,id TEXT NOT NULL,played INTEGER NOT NULL,PRIMARY KEY(account,id));
PRAGMA user_version=1;
""";command.ExecuteNonQuery();tx.Commit();}
        if(version<=1){using var migration=db.BeginTransaction();command.Transaction=migration;command.CommandText="CREATE TABLE IF NOT EXISTS metadata(account TEXT NOT NULL,id TEXT NOT NULL,revision TEXT NOT NULL,title TEXT,artist TEXT,album TEXT,art BLOB,PRIMARY KEY(account,id,revision)); PRAGMA user_version=2;";command.ExecuteNonQuery();migration.Commit();}
    }
    SqliteConnection Open(){var db=new SqliteConnection(connection);db.Open();return db;}
    static void Exec(SqliteConnection db,SqliteTransaction? tx,string sql,params (string,object?)[] args){using var c=db.CreateCommand();c.Transaction=tx;c.CommandText=sql;foreach(var (key,value) in args)c.Parameters.AddWithValue(key,value??DBNull.Value);c.ExecuteNonQuery();}
    public void Replace(string account,Folder root,IReadOnlyList<Track> tracks){using var db=Open();using var tx=db.BeginTransaction();Exec(db,tx,"DELETE FROM tracks WHERE account=$a",("$a",account));foreach(var t in tracks)Insert(db,tx,account,t);Exec(db,tx,"DELETE FROM metadata WHERE account=$a AND NOT EXISTS(SELECT 1 FROM tracks t WHERE t.account=metadata.account AND t.id=metadata.id AND t.revision=metadata.revision)",("$a",account));Exec(db,tx,"INSERT INTO roots VALUES($a,$i,$n) ON CONFLICT(account) DO UPDATE SET id=excluded.id,name=excluded.name",("$a",account),("$i",root.Id),("$n",root.Name));tx.Commit();}
    static void Insert(SqliteConnection db,SqliteTransaction? tx,string account,Track t)=>Exec(db,tx,"INSERT OR REPLACE INTO tracks VALUES($a,$i,$n,$f,$b,$r,$s,$m,$l,$h)",("$a",account),("$i",t.Id),("$n",t.Name),("$f",t.FolderId),("$b",t.Album),("$r",t.Revision),("$s",t.Size),("$m",t.Mime),("$l",t.LocalPath),("$h",t.Md5));
    public void Import(Track track){using var db=Open();Insert(db,null,"local",track);}
    public void ImportBatch(IReadOnlyList<Track> tracks,CancellationToken ct){using var db=Open();using var tx=db.BeginTransaction();foreach(var track in tracks){ct.ThrowIfCancellationRequested();Insert(db,tx,"local",track);}ct.ThrowIfCancellationRequested();tx.Commit();}
    public Folder? Root(string account){using var db=Open();using var c=db.CreateCommand();c.CommandText="SELECT id,name FROM roots WHERE account=$a";c.Parameters.AddWithValue("$a",account);using var r=c.ExecuteReader();return r.Read()?new(r.GetString(0),r.GetString(1)):null;}
    public IReadOnlyList<Track> Tracks(string account,string view="all",string? playlist=null){using var db=Open();using var c=db.CreateCommand();c.CommandText="SELECT t.id,t.name,t.folder,t.album,t.revision,t.size,t.mime,t.local,t.md5 FROM tracks t WHERE t.account=$a "+(view switch{"favourites"=>"AND EXISTS(SELECT 1 FROM favourites f WHERE f.account=t.account AND f.id=t.id) ORDER BY t.name","history"=>"AND EXISTS(SELECT 1 FROM history h WHERE h.account=t.account AND h.id=t.id) ORDER BY (SELECT played FROM history h WHERE h.account=t.account AND h.id=t.id) DESC","playlist"=>"AND EXISTS(SELECT 1 FROM members m WHERE m.account=t.account AND m.playlist=$p AND m.track=t.id) ORDER BY (SELECT position FROM members m WHERE m.account=t.account AND m.playlist=$p AND m.track=t.id)",_=>"ORDER BY t.name"});c.Parameters.AddWithValue("$a",account);if(view=="playlist")c.Parameters.AddWithValue("$p",playlist!);using var r=c.ExecuteReader();var result=new List<Track>();while(r.Read())result.Add(new(r.GetString(0),r.GetString(1),r.GetString(2),r.GetString(3),r.GetString(4),r.GetInt64(5),r.GetString(6),r.IsDBNull(7)?null:r.GetString(7),r.IsDBNull(8)?null:r.GetString(8)));return result;}
    public Dictionary<string,MusicMetadata> MetadataFor(string account){
        using var db=Open();using var c=db.CreateCommand();c.CommandText="SELECT m.id,m.title,m.artist,m.album FROM metadata m JOIN tracks t ON t.account=m.account AND t.id=m.id AND t.revision=m.revision WHERE m.account=$a";c.Parameters.AddWithValue("$a",account);using var reader=c.ExecuteReader();var result=new Dictionary<string,MusicMetadata>();
        while(reader.Read())result[reader.GetString(0)]=new(reader.IsDBNull(1)?null:reader.GetString(1),reader.IsDBNull(2)?null:reader.GetString(2),reader.IsDBNull(3)?null:reader.GetString(3));return result;
    }
    // Album groups are identified by the exact folder ID within an account, not by display name or tags.
    // Pick a row ID first, so that even a sort never buffers all candidate artwork blobs.
    public byte[]? AlbumArtwork(string account, string folderId)
    {
        using var db = Open();
        using var command = db.CreateCommand();
        command.CommandText = """
            SELECT art FROM metadata WHERE rowid = (
                SELECT m.rowid FROM tracks AS t
                JOIN metadata AS m ON m.account = t.account AND m.id = t.id AND m.revision = t.revision
                WHERE t.account = $account AND t.folder = $folder
                  AND typeof(m.art) = 'blob' AND length(m.art) BETWEEN 1 AND $max
                ORDER BY t.id LIMIT 1
            )
            """;
        command.Parameters.AddWithValue("$account", account);
        command.Parameters.AddWithValue("$folder", folderId);
        command.Parameters.AddWithValue("$max", MaxArtworkBytes);
        return command.ExecuteScalar() as byte[];
    }
    public MusicMetadata? Metadata(string account,Track track){
        using var db=Open();using var c=db.CreateCommand();c.CommandText="SELECT title,artist,album,art FROM metadata WHERE account=$a AND id=$i AND revision=$r";c.Parameters.AddWithValue("$a",account);c.Parameters.AddWithValue("$i",track.Id);c.Parameters.AddWithValue("$r",track.Revision);using var reader=c.ExecuteReader();return reader.Read()?new(reader.IsDBNull(0)?null:reader.GetString(0),reader.IsDBNull(1)?null:reader.GetString(1),reader.IsDBNull(2)?null:reader.GetString(2),reader.IsDBNull(3)?null:(byte[])reader.GetValue(3)):null;
    }
    public void SaveMetadata(string account,Track track,MusicMetadata data){
        if(data.Artwork?.Length>MaxArtworkBytes)throw new InvalidDataException("Artwork too large.");
        using var db=Open();Exec(db,null,"INSERT OR REPLACE INTO metadata SELECT $a,$i,$r,$t,$p,$b,$art WHERE EXISTS(SELECT 1 FROM tracks WHERE account=$a AND id=$i AND revision=$r)",("$a",account),("$i",track.Id),("$r",track.Revision),("$t",data.Title),("$p",data.Artist),("$b",data.EmbeddedAlbum),("$art",data.Artwork));
    }
    public void Favourite(string account,string id){using var db=Open();using var tx=db.BeginTransaction();using var c=db.CreateCommand();c.Transaction=tx;c.CommandText="DELETE FROM favourites WHERE account=$a AND id=$i";c.Parameters.AddWithValue("$a",account);c.Parameters.AddWithValue("$i",id);if(c.ExecuteNonQuery()==0)Exec(db,tx,"INSERT INTO favourites VALUES($a,$i)",("$a",account),("$i",id));tx.Commit();}
    public void Played(string account,string id){using var db=Open();Exec(db,null,"INSERT OR REPLACE INTO history VALUES($a,$i,$t)",("$a",account),("$i",id),("$t",DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()));}
    public void RemoveAccount(string account){if(account=="local")throw new InvalidOperationException();using var db=Open();using var tx=db.BeginTransaction();foreach(var table in new[]{"members","playlists","history","favourites","metadata","tracks","roots"})Exec(db,tx,"DELETE FROM "+table+" WHERE account=$a",("$a",account));tx.Commit();}
}
