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
    public static void Verify(string path,X509Certificate2 expected,Action<string>? diagnostic=null){
        ReleaseSecurity.ValidatePublisher(expected,DateTimeOffset.UtcNow);
        VerifyFixture(path,expected,diagnostic);
    }
    public static void VerifyFixture(string path,X509Certificate2 expected,Action<string>? diagnostic=null){
        using var guard=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read);
        var now=DateTimeOffset.UtcNow;
        if(now.UtcDateTime<expected.NotBefore.ToUniversalTime()||now.UtcDateTime>expected.NotAfter.ToUniversalTime())throw new CryptographicException("Publisher certificate outside validity period.");
        using var raw=X509Certificate.CreateFromSignedFile(path);
        using var signer=X509CertificateLoader.LoadCertificate(raw.GetRawCertData());
        if(!CryptographicOperations.FixedTimeEquals(signer.RawData,expected.RawData))throw new CryptographicException("Executable signer does not match publisher.");
        var file=new FileInfo{Size=(uint)Marshal.SizeOf<FileInfo>(),Path=Path.GetFullPath(path)};
        var ptr=Marshal.AllocHGlobal(Marshal.SizeOf<FileInfo>());
        Marshal.StructureToPtr(file,ptr,false);
        var data=new TrustData{Size=(uint)Marshal.SizeOf<TrustData>(),UIChoice=2,RevocationChecks=0,UnionChoice=1,File=ptr,StateAction=1,ProviderFlags=0x1000};
        var action=new Guid("00AAC56B-CD44-11D0-8CC2-00C04FC295EE");
        try{
            int result=WinVerifyTrust(new IntPtr(-1),ref action,ref data);
            diagnostic?.Invoke($"WinVerifyTrust HRESULT=0x{unchecked((uint)result):X8}");
            if(result!=0&&unchecked((uint)result)!=0x800B0109)throw new CryptographicException("Windows Authenticode integrity/policy check failed: "+unchecked((uint)result).ToString("X8"));
        }finally{data.StateAction=2;WinVerifyTrust(new IntPtr(-1),ref action,ref data);Marshal.DestroyStructure<FileInfo>(ptr);Marshal.FreeHGlobal(ptr);}
        // The publisher exception never extends to the TSA. Independently check RFC 3161 signature, imprint, time and system chain.
        Rfc3161Verification.Verify(guard,expected,now,diagnostic);
    }
}
