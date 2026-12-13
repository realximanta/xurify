using System.Buffers.Binary;
using System.Text;
namespace Xurify.Core;
public record MusicMetadata(string? Title,string? Artist,string? EmbeddedAlbum,byte[]? Artwork=null);
public static class EmbeddedTags
{
    const int MaxTag=2*1024*1024;
    static int SyncSafe(ReadOnlySpan<byte> b)=>b.Length==4&&b[0]<128&&b[1]<128&&b[2]<128&&b[3]<128?(b[0]<<21)|(b[1]<<14)|(b[2]<<7)|b[3]:-1;
    public static int HeaderLength(ReadOnlySpan<byte> h){
        if(h.Length<10||!h[..3].SequenceEqual("ID3"u8)||h[3] is not (3 or 4)||h[5]!=0)return 0;
        int size=SyncSafe(h.Slice(6,4));return size is >0 and <=MaxTag?size+10:0;
    }
    public static MusicMetadata? Parse(ReadOnlySpan<byte> bytes){
        int limit=HeaderLength(bytes);if(limit==0||limit>bytes.Length)return null;
        int version=bytes[3],offset=10;string? title=null,artist=null,album=null;byte[]? artwork=null;
        while(offset+10<=limit){
            var h=bytes.Slice(offset,10);if(h[0]==0)break;string id=Encoding.ASCII.GetString(h[..4]);
            int length=version==4?SyncSafe(h.Slice(4,4)):BinaryPrimitives.ReadInt32BigEndian(h.Slice(4,4));offset+=10;
            if(length<=0||length>limit-offset)break;var frame=bytes.Slice(offset,length);offset+=length;
            if(h[8]!=0||h[9]!=0)continue;
            if(id=="TIT2")title=Text(frame);else if(id=="TPE1")artist=Text(frame);else if(id=="TALB")album=Text(frame);else if(id=="APIC"&&artwork is null)artwork=Picture(frame);
        }
        return title is null&&artist is null&&album is null&&artwork is null?null:new(title,artist,album,artwork);
    }
    static string? Text(ReadOnlySpan<byte> b){
        if(b.Length<2||b[0]>3)return null;
        Encoding enc=b[0] switch{0=>Encoding.Latin1,1=>b.Length>=3&&b[1]==0xfe&&b[2]==0xff?Encoding.BigEndianUnicode:Encoding.Unicode,2=>Encoding.BigEndianUnicode,_=>Encoding.UTF8};
        var value=enc.GetString(b[1..]).Trim('\0','\uFEFF',' ','\r','\n');return value.Length is >0 and <=512?value:null;
    }
    static byte[]? Picture(ReadOnlySpan<byte> b){
        if(b.Length<5||b[0]>3)return null;int mimeEnd=b[1..].IndexOf((byte)0);if(mimeEnd<0||mimeEnd>40)return null;
        var mime=Encoding.ASCII.GetString(b.Slice(1,mimeEnd));if(mime is not ("image/jpeg" or "image/png" or "image/jpg"))return null;
        int offset=mimeEnd+3;if(offset>=b.Length)return null;
        if(b[0] is 1 or 2){while(offset+1<b.Length&&(b[offset]!=0||b[offset+1]!=0))offset+=2;offset+=2;}
        else{int end=b[offset..].IndexOf((byte)0);if(end<0)return null;offset+=end+1;}
        if(offset>=b.Length)return null;var picture=b[offset..];return picture.Length<=MaxTag&&(picture.StartsWith(new byte[]{0xff,0xd8,0xff})||picture.StartsWith(new byte[]{0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a}))?picture.ToArray():null;
    }
}
