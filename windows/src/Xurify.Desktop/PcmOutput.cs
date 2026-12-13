using NAudio.Wave;
using NAudio.Wave.SampleProviders;
namespace Xurify.Desktop;
// Apply per-player software gain and normalize decoder PCM to 16-bit.
// WaveOutEvent.Volume calls waveOutSetVolume, which must never be used before
// Init (unopened handle) and may affect system/device volume rather than Xurify alone.
internal sealed class PcmOutput:IWaveProvider{
    readonly WaveStream source;readonly SampleToWaveProvider16 pcm;
    public PcmOutput(WaveStream source){this.source=source;pcm=new SampleToWaveProvider16(source.ToSampleProvider());}
    public WaveFormat WaveFormat=>pcm.WaveFormat;
    public float Volume{get=>pcm.Volume;set=>pcm.Volume=Math.Clamp(value,0f,1f);}
    public int Read(byte[] buffer,int offset,int count){lock(source)return pcm.Read(buffer,offset,count);}
}
