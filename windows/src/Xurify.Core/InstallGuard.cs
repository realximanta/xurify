using Microsoft.Data.Sqlite;
using Microsoft.Win32;
using System.Runtime.InteropServices;
namespace Xurify.Core;
public static class InstallGuard
{
    public static int ReadSchema(string db){
        if(!File.Exists(db))return 0;
        using var connection=new SqliteConnection(new SqliteConnectionStringBuilder{DataSource=db,Mode=SqliteOpenMode.ReadOnly,Pooling=false,DefaultTimeout=5}.ToString());
        connection.Open();using var cmd=connection.CreateCommand();cmd.CommandText="PRAGMA user_version";
        return Convert.ToInt32(cmd.ExecuteScalar());
    }
    public static void Check(Version requested,int supportedSchema){
        if(RuntimeInformation.OSArchitecture!=Architecture.X64)throw new InvalidOperationException("x64 Windows required.");
        using var mutex=new Mutex(false,"Local\\Xurify.Desktop.v1");
        bool acquired=false;
        try{try{acquired=mutex.WaitOne(0);}catch(AbandonedMutexException){acquired=true;}
            if(!acquired)throw new IOException("Close Xurify before installing.");
            using var key=Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Uninstall\XurifyWindows_is1");
            string? text=key?.GetValue("DisplayVersion") as string;Version? installed=null;
            if(text is not null&&!Version.TryParse(text,out installed))throw new IOException("Unrecognized installed version.");
            string db=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Xurify","Windows","library.db");
            if(!ReleaseSecurity.CanInstall(requested,installed,ReadSchema(db),supportedSchema))throw new IOException("Unsafe downgrade or database schema.");
        }finally{if(acquired)mutex.ReleaseMutex();}
    }
}
