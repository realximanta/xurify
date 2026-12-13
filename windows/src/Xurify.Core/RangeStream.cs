namespace Xurify.Core;
// One MiB in-memory window; no complete-file buffering for PCM WAV.
public sealed class RangeStream(long length,Func<long,int,CancellationToken,Task<byte[]>> fetch,CancellationToken cancellation):Stream
{
    long position,windowStart=-1;byte[] window=[];bool disposed;
    public override bool CanRead=>!disposed;public override bool CanSeek=>!disposed;public override bool CanWrite=>false;public override long Length=>length;
    public override long Position{get=>position;set{if(value<0||value>length)throw new IOException("Invalid seek.");position=value;}}
    public override int Read(byte[] buffer,int offset,int count){
        ObjectDisposedException.ThrowIf(disposed,this);cancellation.ThrowIfCancellationRequested();if(count==0||position==length)return 0;
        if(position<windowStart||position>=windowStart+window.Length){windowStart=position;window=fetch(position,(int)Math.Min(1024*1024,length-position),cancellation).GetAwaiter().GetResult();if(window.Length==0)throw new EndOfStreamException();}
        int n=(int)Math.Min(count,windowStart+window.Length-position);Array.Copy(window,position-windowStart,buffer,offset,n);position+=n;return n;
    }
    public override long Seek(long offset,SeekOrigin origin){Position=origin switch{SeekOrigin.Begin=>offset,SeekOrigin.Current=>checked(position+offset),SeekOrigin.End=>checked(length+offset),_=>throw new ArgumentOutOfRangeException(nameof(origin))};return position;}
    public override void Flush(){}public override void SetLength(long value)=>throw new NotSupportedException();public override void Write(byte[] buffer,int offset,int count)=>throw new NotSupportedException();
    protected override void Dispose(bool disposing){disposed=true;window=[];base.Dispose(disposing);}
}
