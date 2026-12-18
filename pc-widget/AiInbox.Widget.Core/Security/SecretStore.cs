using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;

namespace AiInbox.Widget.Core;

public sealed class SecretStore(string? root = null)
{
    private readonly LocalStateStore files = new(root);
    private const uint CRYPTPROTECT_UI_FORBIDDEN = 1;

    [StructLayout(LayoutKind.Sequential)]
    private struct Blob { public int Length; public IntPtr Data; }

    [DllImport("crypt32.dll", SetLastError = true)]
    private static extern bool CryptProtectData(ref Blob input, IntPtr description, IntPtr entropy,
        IntPtr reserved, IntPtr prompt, uint flags, out Blob output);
    [DllImport("crypt32.dll", SetLastError = true)]
    private static extern bool CryptUnprotectData(ref Blob input, IntPtr description, IntPtr entropy,
        IntPtr reserved, IntPtr prompt, uint flags, out Blob output);
    [DllImport("kernel32.dll")]
    private static extern IntPtr LocalFree(IntPtr memory);

    private static string Transform(string value, bool protect)
    {
        if (!OperatingSystem.IsWindows()) throw new PlatformNotSupportedException();
        byte[] bytes = protect ? Encoding.UTF8.GetBytes(value) : Convert.FromBase64String(value);
        var pin = GCHandle.Alloc(bytes, GCHandleType.Pinned);
        var input = new Blob { Data = pin.AddrOfPinnedObject(), Length = bytes.Length };
        Blob output = default;
        try
        {
            bool ok = protect
                ? CryptProtectData(ref input, 0, 0, 0, 0, CRYPTPROTECT_UI_FORBIDDEN, out output)
                : CryptUnprotectData(ref input, 0, 0, 0, 0, CRYPTPROTECT_UI_FORBIDDEN, out output);
            if (!ok) throw new CryptographicException(Marshal.GetLastWin32Error());
            var buffer = new byte[output.Length];
            try
            {
                Marshal.Copy(output.Data, buffer, 0, buffer.Length);
                return protect ? Convert.ToBase64String(buffer) : Encoding.UTF8.GetString(buffer);
            }
            finally
            {
                CryptographicOperations.ZeroMemory(buffer);
                Marshal.Copy(buffer, 0, output.Data, buffer.Length);
            }
        }
        finally
        {
            if (output.Data != 0) LocalFree(output.Data);
            CryptographicOperations.ZeroMemory(bytes);
            pin.Free();
        }
    }

    public string? Get(string key) => files.Read<Dictionary<string, string>>("secrets.json")
        .TryGetValue(key, out var cipher) ? Transform(cipher, false) : null;

    public void Set(string key, string? value)
    {
        var entries = files.Read<Dictionary<string, string>>("secrets.json");
        if (string.IsNullOrEmpty(value)) entries.Remove(key);
        else entries[key] = Transform(value, true);
        files.Write("secrets.json", entries);
    }
}
