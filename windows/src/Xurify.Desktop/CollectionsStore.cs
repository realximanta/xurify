using Microsoft.Data.Sqlite;
using Xurify.Core;
namespace Xurify.Desktop;
public record Playlist(string Id,string Name);
public sealed class CollectionsStore(string path)
{
    SqliteConnection Open(){var c=new SqliteConnection(new SqliteConnectionStringBuilder{DataSource=path,ForeignKeys=true}.ToString());c.Open();return c;}
    public IReadOnlyList<Playlist> List(string account){using var db=Open();using var c=db.CreateCommand();c.CommandText="SELECT id,name FROM playlists WHERE account=$a ORDER BY name";c.Parameters.AddWithValue("$a",account);using var r=c.ExecuteReader();var list=new List<Playlist>();while(r.Read())list.Add(new(r.GetString(0),r.GetString(1)));return list;}
    public void Create(string account,string name)=>Execute("INSERT INTO playlists VALUES($a,$p,$n)",account,Guid.NewGuid().ToString("N"),name);
    public void Rename(string account,string playlist,string name)=>Execute("UPDATE playlists SET name=$n WHERE account=$a AND id=$p",account,playlist,name);
    public void Remove(string account,string playlist,string track)=>Execute("DELETE FROM members WHERE account=$a AND playlist=$p AND track=$n",account,playlist,track);
    public void Delete(string account,string playlist)=>Execute("DELETE FROM playlists WHERE account=$a AND id=$p",account,playlist,null);
    public void Add(string account,string playlist,string track)=>Execute("INSERT OR IGNORE INTO members SELECT $a,$p,$n,COALESCE(MAX(position),-1)+1 FROM members WHERE account=$a AND playlist=$p",account,playlist,track);
    void Execute(string sql,string account,string playlist,string? value){using var db=Open();using var c=db.CreateCommand();c.CommandText=sql;c.Parameters.AddWithValue("$a",account);c.Parameters.AddWithValue("$p",playlist);if(value is not null)c.Parameters.AddWithValue("$n",value);c.ExecuteNonQuery();}
    public IReadOnlyList<Track> Tracks(string account,string playlist,IReadOnlyList<Track> tracks){using var db=Open();using var c=db.CreateCommand();c.CommandText="SELECT track FROM members WHERE account=$a AND playlist=$p ORDER BY position";c.Parameters.AddWithValue("$a",account);c.Parameters.AddWithValue("$p",playlist);using var r=c.ExecuteReader();var lookup=tracks.ToDictionary(t=>t.Id);var result=new List<Track>();while(r.Read())if(lookup.TryGetValue(r.GetString(0),out var t))result.Add(t);return result;}
}
