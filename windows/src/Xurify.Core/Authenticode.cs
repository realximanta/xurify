using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
namespace Xurify.Core;
// WinVerifyTrust applies the Windows PE Authenticode SIP, including the executable digest.
// A self-signed root is allowed only for the exact pinned signer and explicit untrusted-root result.
public static class Authenticode
{
    [StructLayout(LayoutKind.Sequential,CharSet=CharSet.Unicode)]
    struct FileInfo {public uint Size;[MarshalAs(UnmanagedType.LPWStr)]public string Path;public IntPtr Handle,KnownSubject;}
    [StructLayout(LayoutKind.Sequential)]
    struct TrustData {public uint Size;public IntPtr PolicyCallback,SipClient;public uint UIChoice,RevocationChecks,UnionChoice;public IntPtr File;public uint StateAction;public IntPtr StateData,UrlReference;public uint ProviderFlags,UIContext;public IntPtr SignatureSettings;}
    [DllImport("wintrust.dll",ExactSpelling=true,PreserveSig=true)]
    static extern int WinVerifyTrust(IntPtr window,ref Guid action,ref TrustData data);
    [StructLayout(LayoutKind.Sequential)]
    struct ProviderSigner {
        public uint Size;
        public System.Runtime.InteropServices.ComTypes.FILETIME VerifyAsOf;
        public uint CertCount;
        public IntPtr CertChain;
        public uint SignerType;
        public IntPtr SignerInfo;
        public uint Error,CounterSignerCount;
        public IntPtr CounterSigners,ChainContext;
    }
    [StructLayout(LayoutKind.Sequential)]
    struct ProviderCert {public uint Size;public IntPtr Certificate;}
    [StructLayout(LayoutKind.Sequential)]
    struct CertContext {public uint Encoding;public IntPtr Encoded;public uint Size;public IntPtr Info,Store;}
    [StructLayout(LayoutKind.Sequential)]
    struct TrustStatus {public uint Error,Info;}
    [StructLayout(LayoutKind.Sequential)]
    struct ChainContext {public uint Size;public TrustStatus Trust;}
    [DllImport("wintrust.dll",ExactSpelling=true)]
    static extern IntPtr WTHelperProvDataFromStateData(IntPtr state);
    [DllImport("wintrust.dll",ExactSpelling=true)]
    static extern IntPtr WTHelperGetProvSignerFromChain(IntPtr provider,uint signer,[MarshalAs(UnmanagedType.Bool)]bool counterSigner,uint counterIndex);
    [DllImport("wintrust.dll",ExactSpelling=true)]
    static extern IntPtr WTHelperGetProvCertFromChain(IntPtr signer,uint cert);
    static void VerifyNativeSigner(IntPtr state,X509Certificate2 expected,uint result,Action<string>? diagnostic){
        var provider=WTHelperProvDataFromStateData(state);
        if(provider==IntPtr.Zero)throw new CryptographicException("Missing native trust state.");
        var ptr=WTHelperGetProvSignerFromChain(provider,0,false,0);
        if(ptr==IntPtr.Zero)throw new CryptographicException("Missing native signer state.");
        var signer=Marshal.PtrToStructure<ProviderSigner>(ptr);
        var leaf=WTHelperGetProvCertFromChain(ptr,0);
        if(leaf==IntPtr.Zero||signer.ChainContext==IntPtr.Zero)throw new CryptographicException("Missing native signer chain.");
        var context=Marshal.PtrToStructure<ProviderCert>(leaf).Certificate;
        if(context==IntPtr.Zero)throw new CryptographicException("Missing native signer certificate.");
        var cert=Marshal.PtrToStructure<CertContext>(context);
        if(cert.Size==0||cert.Size>1024*1024||cert.Encoded==IntPtr.Zero)throw new CryptographicException("Invalid native signer certificate.");
        var bytes=new byte[cert.Size];Marshal.Copy(cert.Encoded,bytes,0,bytes.Length);
        if(!CryptographicOperations.FixedTimeEquals(bytes,expected.RawData))throw new CryptographicException("Native signer does not match pinned publisher.");
        uint chain=Marshal.PtrToStructure<ChainContext>(signer.ChainContext).Trust.Error;
        diagnostic?.Invoke($"Native publisher provider error=0x{signer.Error:X8}; chain error=0x{chain:X8}");
        if(result==0x800B0109u){
            // The untrusted-root exception is solely for the exact self-signed publisher, not its timestamp.
            if(signer.CertCount!=1||expected.Subject!=expected.Issuer||chain!=0x20u||
                (signer.Error!=0&&signer.Error!=0x800B0109u))throw new CryptographicException("Unexpected native publisher trust failure.");
        }else if(chain!=0||signer.Error!=0)throw new CryptographicException("Unexpected native publisher trust failure.");
    }
    public static void Verify(string path,X509Certificate2 expected,Action<string>? diagnostic=null){
        ReleaseSecurity.ValidatePublisher(expected,DateTimeOffset.UtcNow);
        VerifyFixture(path,expected,diagnostic);
    }
    public static void VerifyFixture(string path,X509Certificate2 expected,Action<string>? diagnostic=null){
        using var guard=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read);
        var now=DateTimeOffset.UtcNow;
        if(now.UtcDateTime<expected.NotBefore.ToUniversalTime()||now.UtcDateTime>expected.NotAfter.ToUniversalTime())throw new CryptographicException("Publisher certificate outside validity period.");
        var file=new FileInfo{Size=(uint)Marshal.SizeOf<FileInfo>(),Path=Path.GetFullPath(path),Handle=guard.SafeFileHandle.DangerousGetHandle()};
        var ptr=Marshal.AllocHGlobal(Marshal.SizeOf<FileInfo>());
        Marshal.StructureToPtr(file,ptr,false);
        var data=new TrustData{Size=(uint)Marshal.SizeOf<TrustData>(),UIChoice=2,RevocationChecks=0,UnionChoice=1,File=ptr,StateAction=1,ProviderFlags=0x1000};
        var action=new Guid("00AAC56B-CD44-11D0-8CC2-00C04FC295EE");
        try{
            int result=WinVerifyTrust(new IntPtr(-1),ref action,ref data);
            diagnostic?.Invoke($"WinVerifyTrust HRESULT=0x{unchecked((uint)result):X8}");
            if(result!=0&&unchecked((uint)result)!=0x800B0109)throw new CryptographicException("Windows Authenticode integrity/policy check failed: "+unchecked((uint)result).ToString("X8"));
            VerifyNativeSigner(data.StateData,expected,unchecked((uint)result),diagnostic);
        }finally{data.StateAction=2;WinVerifyTrust(new IntPtr(-1),ref action,ref data);Marshal.DestroyStructure<FileInfo>(ptr);Marshal.FreeHGlobal(ptr);}
        // The publisher exception never extends to the TSA. Independently check RFC 3161 signature, imprint, time and system chain.
        Rfc3161Verification.Verify(guard,expected,now,diagnostic);
    }
}
