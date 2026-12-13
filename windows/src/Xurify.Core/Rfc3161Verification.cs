using System.Formats.Asn1;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
namespace Xurify.Core;

// SignTool /tr produces a single embedded Authenticode signature with a Microsoft RFC 3161 unsigned attribute.
// Reject ambiguous/multiple signatures rather than trusting a timestamp from a different signer.
internal static class Rfc3161Verification
{
    const string Sha256="2.16.840.1.101.3.4.2.1", TimestampOid="1.3.6.1.4.1.311.3.3.1", TimeStampingEku="1.3.6.1.5.5.7.3.8";
    static readonly Asn1Tag Context0=new(TagClass.ContextSpecific,0,true),Context1=new(TagClass.ContextSpecific,1,true);
    [StructLayout(LayoutKind.Sequential)] struct Blob {public uint Size;public IntPtr Data;}
    [StructLayout(LayoutKind.Sequential)] struct Algorithm {public IntPtr Oid;public Blob Parameters;}
    [StructLayout(LayoutKind.Sequential)] struct TimestampContext {public uint Size;public IntPtr Encoded,Info;}
    [StructLayout(LayoutKind.Sequential)] struct TimestampInfoPrefix {public uint Version;public IntPtr Policy;public Algorithm Hash;public Blob Imprint,Serial;public uint TimeLow,TimeHigh;}
    [StructLayout(LayoutKind.Sequential)] struct CertContext {public uint Encoding;public IntPtr Encoded;public uint Size;public IntPtr Info,Store;}
    [DllImport("crypt32.dll",SetLastError=true)] [return:MarshalAs(UnmanagedType.Bool)]
    static extern bool CryptVerifyTimeStampSignature(byte[] token,uint tokenSize,byte[] data,uint dataSize,IntPtr additionalStore,out IntPtr context,out IntPtr signer,out IntPtr store);
    [DllImport("crypt32.dll")] static extern void CryptMemFree(IntPtr ptr);
    [DllImport("crypt32.dll")] [return:MarshalAs(UnmanagedType.Bool)] static extern bool CertFreeCertificateContext(IntPtr ptr);
    [DllImport("crypt32.dll")] [return:MarshalAs(UnmanagedType.Bool)] static extern bool CertCloseStore(IntPtr store,uint flags);
    [DllImport("crypt32.dll")] static extern IntPtr CertEnumCertificatesInStore(IntPtr store,IntPtr previous);
    static X509Certificate2 CopyCertificate(IntPtr ptr){
        var c=Marshal.PtrToStructure<CertContext>(ptr);
        if(c.Size==0||c.Size>1024*1024)throw new CryptographicException("Invalid TSA certificate size.");
        var bytes=new byte[c.Size];Marshal.Copy(c.Encoded,bytes,0,bytes.Length);return X509CertificateLoader.LoadCertificate(bytes);
    }
    static (byte[] Signature,byte[] Token) ReadTimestamp(Stream file){
        using var reader=new BinaryReader(file,System.Text.Encoding.UTF8,true);
        if(file.Length<128||reader.ReadUInt16()!=0x5a4d)throw new CryptographicException("Invalid PE.");
        file.Position=0x3c;long pe=reader.ReadUInt32();
        if(pe<64||pe>file.Length-24)throw new CryptographicException("Invalid PE header.");
        file.Position=pe;if(reader.ReadUInt32()!=0x4550)throw new CryptographicException("Invalid PE signature.");
        file.Position=pe+20;int optionalSize=reader.ReadUInt16();long optional=pe+24;
        if(optional+optionalSize>file.Length)throw new CryptographicException("Invalid optional header.");
        file.Position=optional;int magic=reader.ReadUInt16();int dirs=magic==0x20b?112:magic==0x10b?96:throw new CryptographicException("Invalid PE type.");
        if(optionalSize<dirs+40)throw new CryptographicException("Missing certificate directory.");
        file.Position=optional+dirs-4;if(reader.ReadUInt32()<5)throw new CryptographicException("Missing certificate directory.");
        file.Position=optional+dirs+32;long offset=reader.ReadUInt32();long size=reader.ReadUInt32();
        if(offset<optional+optionalSize||offset%8!=0||size<8||size>16*1024*1024||offset+size>file.Length)throw new CryptographicException("Invalid certificate directory.");
        file.Position=offset;long length=reader.ReadUInt32();
        if(length<8||length>size||((length+7)&~7L)!=size||reader.ReadUInt16()!=0x0200||reader.ReadUInt16()!=2)throw new CryptographicException("Expected one embedded PKCS#7 signature.");
        byte[] raw=reader.ReadBytes((int)(size-8));var input=new AsnReader(raw,AsnEncodingRules.BER);var encoded=input.ReadEncodedValue();
        if(raw.AsSpan(encoded.Length).IndexOfAnyExcept((byte)0)>=0)throw new CryptographicException("Unexpected certificate padding.");
        var outer=new AsnReader(encoded,AsnEncodingRules.BER);var content=outer.ReadSequence();outer.ThrowIfNotEmpty();
        if(content.ReadObjectIdentifier()!="1.2.840.113549.1.7.2")throw new CryptographicException("Expected SignedData.");
        var wrapper=content.ReadSequence(Context0);var signed=wrapper.ReadSequence();wrapper.ThrowIfNotEmpty();content.ThrowIfNotEmpty();
        signed.ReadInteger();signed.ReadSetOf(true);signed.ReadEncodedValue(); // encapsulated Authenticode content
        if(signed.HasData&&signed.PeekTag().HasSameClassAndValue(Context0))signed.ReadEncodedValue();
        if(signed.HasData&&signed.PeekTag().HasSameClassAndValue(Context1))signed.ReadEncodedValue();
        var signers=signed.ReadSetOf(true);signed.ThrowIfNotEmpty();var signer=signers.ReadSequence();signers.ThrowIfNotEmpty();
        signer.ReadInteger();signer.ReadEncodedValue();var digest=signer.ReadSequence();
        if(digest.ReadObjectIdentifier()!=Sha256)throw new CryptographicException("Expected SHA-256 executable signature.");
        if(signer.HasData&&signer.PeekTag().HasSameClassAndValue(Context0))signer.ReadEncodedValue();
        signer.ReadSequence();byte[] signature=signer.ReadOctetString();
        if(signature.Length==0||!signer.HasData)throw new CryptographicException("RFC 3161 timestamp required.");
        var attributes=signer.ReadSetOf(true,Context1);signer.ThrowIfNotEmpty();byte[]? token=null;
        while(attributes.HasData){
            var attr=attributes.ReadSequence();string oid=attr.ReadObjectIdentifier();var values=attr.ReadSetOf(true);attr.ThrowIfNotEmpty();
            if(oid==TimestampOid){if(token is not null)throw new CryptographicException("Multiple timestamp attributes.");token=values.ReadEncodedValue().ToArray();values.ThrowIfNotEmpty();}
            else if(oid=="1.3.6.1.4.1.311.2.4.1"||oid=="1.2.840.113549.1.9.6")throw new CryptographicException("Unexpected nested signature or legacy countersignature.");
        }
        return (signature,token??throw new CryptographicException("RFC 3161 timestamp required."));
    }
    internal static void Verify(Stream file,X509Certificate2 publisher,DateTimeOffset now,Action<string>? diagnostic){
        byte[] signature,token;
        try{(signature,token)=ReadTimestamp(file);}catch(AsnContentException e){throw new CryptographicException("Invalid Authenticode timestamp encoding.",e);}
        IntPtr ctx=IntPtr.Zero,signer=IntPtr.Zero,store=IntPtr.Zero,entry=IntPtr.Zero;
        var extras=new X509Certificate2Collection();
        try{
            if(!CryptVerifyTimeStampSignature(token,(uint)token.Length,signature,(uint)signature.Length,IntPtr.Zero,out ctx,out signer,out store))
                throw new CryptographicException($"RFC 3161 signature/imprint check failed: 0x{unchecked((uint)Marshal.GetLastWin32Error()):X8}");
            if(ctx==IntPtr.Zero||signer==IntPtr.Zero||store==IntPtr.Zero)throw new CryptographicException("Incomplete TSA verification context.");
            var ts=Marshal.PtrToStructure<TimestampContext>(ctx);
            if(ts.Info==IntPtr.Zero)throw new CryptographicException("Missing timestamp info.");
            var info=Marshal.PtrToStructure<TimestampInfoPrefix>(ts.Info);
            if(info.Version!=1||Marshal.PtrToStringAnsi(info.Hash.Oid)!=Sha256)throw new CryptographicException("Expected RFC 3161 SHA-256 imprint.");
            var time=DateTime.FromFileTimeUtc((long)(((ulong)info.TimeHigh<<32)|info.TimeLow));
            if(time<publisher.NotBefore.ToUniversalTime()||time>publisher.NotAfter.ToUniversalTime()||time>now.UtcDateTime.AddMinutes(5))throw new CryptographicException("Timestamp outside publisher validity.");
            using var tsa=CopyCertificate(signer);
            if(!tsa.Extensions.OfType<X509EnhancedKeyUsageExtension>().Any(x=>x.Critical&&x.EnhancedKeyUsages.Count==1&&x.EnhancedKeyUsages[0].Value==TimeStampingEku))
                throw new CryptographicException("TSA lacks exclusive critical timestamping EKU.");
            while((entry=CertEnumCertificatesInStore(store,entry))!=IntPtr.Zero)extras.Add(CopyCertificate(entry));
            using var chain=new X509Chain();
            chain.ChainPolicy.ExtraStore.AddRange(extras);chain.ChainPolicy.ApplicationPolicy.Add(new Oid(TimeStampingEku));
            chain.ChainPolicy.VerificationTime=time;chain.ChainPolicy.RevocationMode=X509RevocationMode.Online;chain.ChainPolicy.RevocationFlag=X509RevocationFlag.ExcludeRoot;chain.ChainPolicy.UrlRetrievalTimeout=TimeSpan.FromSeconds(15);
            if(!chain.Build(tsa))throw new CryptographicException("TSA system-chain verification failed: "+string.Join(",",chain.ChainStatus.Select(x=>x.Status)));
            diagnostic?.Invoke($"RFC3161 SHA256 timestamp={time:O}; TSA system chain valid");
        }finally{
            foreach(var cert in extras)cert.Dispose();
            if(entry!=IntPtr.Zero)CertFreeCertificateContext(entry);
            if(signer!=IntPtr.Zero)CertFreeCertificateContext(signer);
            if(store!=IntPtr.Zero)CertCloseStore(store,0);
            if(ctx!=IntPtr.Zero)CryptMemFree(ctx);
        }
    }
}
