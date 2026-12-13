using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
namespace Xurify.Core;
public static class Authenticode
{
    const uint UntrustedRoot=0x800B0109;
    [StructLayout(LayoutKind.Sequential,CharSet=CharSet.Unicode)]
    struct FileInfo {public uint Size;[MarshalAs(UnmanagedType.LPWStr)]public string Path;public IntPtr Handle,KnownSubject;}
    [StructLayout(LayoutKind.Sequential)]
    struct TrustData {public uint Size;public IntPtr PolicyCallback,SipClient;public uint UIChoice,RevocationChecks,UnionChoice;public IntPtr File;public uint StateAction;public IntPtr StateData,UrlReference;public uint ProviderFlags,UIContext;public IntPtr SignatureSettings;}
    // Prefixes of CRYPT_PROVIDER_SGNR and CRYPT_PROVIDER_CERT (native wintrust.h).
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
    struct TrustStatus {public uint Error,Info;}
    [StructLayout(LayoutKind.Sequential)]
    struct ChainContext {public uint Size;public TrustStatus Trust;}
    [DllImport("wintrust.dll",ExactSpelling=true,PreserveSig=true)]
    static extern int WinVerifyTrust(IntPtr window,ref Guid action,ref TrustData data);
    [DllImport("wintrust.dll",ExactSpelling=true)]
    static extern IntPtr WTHelperProvDataFromStateData(IntPtr state);
    [DllImport("wintrust.dll",ExactSpelling=true)]
    static extern IntPtr WTHelperGetProvSignerFromChain(IntPtr provider,uint signer,[MarshalAs(UnmanagedType.Bool)]bool counterSigner,uint counterIndex);
    [DllImport("wintrust.dll",ExactSpelling=true)]
    static extern IntPtr WTHelperGetProvCertFromChain(IntPtr signer,uint cert);
    static ProviderSigner ReadSigner(IntPtr ptr){
        if(ptr==IntPtr.Zero)throw new CryptographicException("Missing native signer state.");
        return Marshal.PtrToStructure<ProviderSigner>(ptr);
    }
    static X509Certificate2 ReadCertificate(IntPtr ptr){
        var p=WTHelperGetProvCertFromChain(ptr,0);
        if(p==IntPtr.Zero)throw new CryptographicException("Missing native signer certificate.");
        var cert=Marshal.PtrToStructure<ProviderCert>(p);
        if(cert.Certificate==IntPtr.Zero)throw new CryptographicException("Missing native certificate context.");
        return new X509Certificate2(cert.Certificate);
    }
    static uint ChainErrors(ProviderSigner signer){
        if(signer.ChainContext==IntPtr.Zero)throw new CryptographicException("Missing native certificate chain.");
        return Marshal.PtrToStructure<ChainContext>(signer.ChainContext).Trust.Error;
    }
    public static void Verify(string path,X509Certificate2 expected,Action<string>? log=null){
        ReleaseSecurity.ValidatePublisher(expected,DateTimeOffset.UtcNow);
        VerifyFixture(path,expected,log);
    }
    public static void VerifyFixture(string path,X509Certificate2 expected,Action<string>? log=null){
        var now=DateTime.UtcNow;
        if(expected.HasPrivateKey||now<expected.NotBefore.ToUniversalTime()||now>expected.NotAfter.ToUniversalTime())throw new CryptographicException("Expected public certificate is invalid or expired.");
        // Keep the file stable while the native provider evaluates the PE digest.
        using var locked=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read);
        var file=new FileInfo{Size=(uint)Marshal.SizeOf<FileInfo>(),Path=Path.GetFullPath(path),Handle=locked.SafeFileHandle.DangerousGetHandle()};
        var ptr=Marshal.AllocHGlobal(Marshal.SizeOf<FileInfo>());
        Marshal.StructureToPtr(file,ptr,false);
        var data=new TrustData{Size=(uint)Marshal.SizeOf<TrustData>(),UIChoice=2,RevocationChecks=0,UnionChoice=1,File=ptr,StateAction=1,ProviderFlags=0x1000};
        var action=new Guid("00AAC56B-CD44-11D0-8CC2-00C04FC295EE");
        try{
            uint result=unchecked((uint)WinVerifyTrust(new IntPtr(-1),ref action,ref data));
            log?.Invoke($"WinVerifyTrust=0x{result:X8}");
            if(result!=0&&result!=UntrustedRoot)throw new CryptographicException($"Windows Authenticode integrity/policy check failed: 0x{result:X8}");
            var provider=WTHelperProvDataFromStateData(data.StateData);
            if(provider==IntPtr.Zero)throw new CryptographicException("Missing native trust provider state.");
            var signerPtr=WTHelperGetProvSignerFromChain(provider,0,false,0);
            var signer=ReadSigner(signerPtr);
            using var certificate=ReadCertificate(signerPtr);
            if(!CryptographicOperations.FixedTimeEquals(certificate.RawData,expected.RawData))throw new CryptographicException("Executable signer does not match publisher.");
            uint chain=ChainErrors(signer);
            log?.Invoke($"Publisher provider error=0x{signer.Error:X8}; chain error=0x{chain:X8}");
            // CERT_TRUST_IS_UNTRUSTED_ROOT is the only allowed chain error for the exact self-signed leaf.
            if((signer.Error!=0&&signer.Error!=UntrustedRoot)||(chain&~0x20u)!=0||
                (result==UntrustedRoot&&(chain!=0x20u||signer.CertCount!=1||certificate.Subject!=certificate.Issuer)))
                throw new CryptographicException("Unexpected publisher trust failure.");
            if(signer.CounterSignerCount!=1)throw new CryptographicException("Exactly one verified timestamp is required.");
            var timestampPtr=WTHelperGetProvSignerFromChain(provider,0,true,0);
            var timestamp=ReadSigner(timestampPtr);
            uint timestampChain=ChainErrors(timestamp);
            log?.Invoke($"Timestamp provider error=0x{timestamp.Error:X8}; chain error=0x{timestampChain:X8}");
            if(timestamp.Error!=0||timestampChain!=0)throw new CryptographicException("Timestamp trust verification failed.");
            using var tsa=ReadCertificate(timestampPtr);
            if(!tsa.Extensions.OfType<X509EnhancedKeyUsageExtension>().Any(x=>x.EnhancedKeyUsages.Cast<Oid>().Any(o=>o.Value=="1.3.6.1.5.5.7.3.8")))throw new CryptographicException("Timestamp certificate lacks timestamping EKU.");
            long ticks=((long)(uint)signer.VerifyAsOf.dwHighDateTime<<32)|(uint)signer.VerifyAsOf.dwLowDateTime;
            var at=DateTime.FromFileTimeUtc(ticks);
            if(at<certificate.NotBefore.ToUniversalTime()||at>certificate.NotAfter.ToUniversalTime()||at<tsa.NotBefore.ToUniversalTime()||at>tsa.NotAfter.ToUniversalTime()||at>now.AddMinutes(5))throw new CryptographicException("Timestamp outside certificate validity.");
            log?.Invoke($"Verified timestamp UTC={at:O}; exact publisher pin matched.");
        }finally{data.StateAction=2;WinVerifyTrust(new IntPtr(-1),ref action,ref data);Marshal.DestroyStructure<FileInfo>(ptr);Marshal.FreeHGlobal(ptr);}
    }
}
