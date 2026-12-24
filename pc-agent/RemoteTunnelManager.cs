using System.Diagnostics;
using System.Text.RegularExpressions;

namespace PcTempAgent;

/// <summary>
/// Manages an optional Cloudflare Quick Tunnel (cloudflared) so the PC Agent
/// is securely reachable from anywhere in the world over HTTPS/WSS with zero
/// router port-forwarding. Does not modify existing ~/.cloudflared/config.yml.
/// </summary>
public sealed partial class RemoteTunnelManager : IDisposable
{
    private readonly int _localPort;
    private Process? _process;
    private bool _disposed;
    private int _generation;

    public string? PublicUrl { get; private set; }
    public bool IsRunning => _process is { HasExited: false };
    public string Status { get; private set; } = "Stopped";

    public event Action<string?, string>? OnStatusChanged;

    [GeneratedRegex(@"https://[a-z0-9-]+\.trycloudflare\.com", RegexOptions.IgnoreCase)]
    private static partial Regex TryCloudflareRegex();

    public RemoteTunnelManager(int localPort)
    {
        _localPort = localPort;
    }

    public static string? FindCloudflaredPath()
    {
        var candidates = new[]
        {
            @"C:\Program Files (x86)\cloudflared\cloudflared.exe",
            @"C:\Program Files\cloudflared\cloudflared.exe"
        };
        foreach (var path in candidates)
        {
            if (File.Exists(path)) return path;
        }

        var envPath = Environment.GetEnvironmentVariable("PATH") ?? "";
        foreach (var dir in envPath.Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries))
        {
            try
            {
                var p = Path.Combine(dir.Trim(), "cloudflared.exe");
                if (File.Exists(p)) return p;
            }
            catch
            {
                // Ignore invalid PATH entry
            }
        }
        return null;
    }

    public bool StartTunnel(string? configuredRemoteUrl = null)
    {
        var namedCfg = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            "PcTempAgent",
            "cloudflared.yml");

        if (File.Exists(namedCfg))
        {
            return StartNamedTunnel(namedCfg, configuredRemoteUrl);
        }
        return StartQuickTunnel();
    }

    public bool StartNamedTunnel(string configPath, string? configuredRemoteUrl)
    {
        Stop();

        var exe = FindCloudflaredPath();
        if (exe == null)
        {
            SetStatus(null, "cloudflared.exe not found");
            return false;
        }

        try
        {
            var psi = new ProcessStartInfo(exe, $"--config \"{configPath}\" --no-autoupdate tunnel run")
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true
            };

            var gen = Interlocked.Increment(ref _generation);
            var proc = new Process { StartInfo = psi, EnableRaisingEvents = true };
            proc.OutputDataReceived += (_, e) => { if (gen == Volatile.Read(ref _generation)) HandleNamedOutput(e.Data, configuredRemoteUrl); };
            proc.ErrorDataReceived += (_, e) => { if (gen == Volatile.Read(ref _generation)) HandleNamedOutput(e.Data, configuredRemoteUrl); };
            proc.Exited += (_, _) =>
            {
                if (!_disposed && gen == Volatile.Read(ref _generation))
                {
                    SetStatus(configuredRemoteUrl, "Named tunnel stopped");
                }
            };

            if (!proc.Start())
            {
                SetStatus(configuredRemoteUrl, "Failed to start cloudflared");
                return false;
            }

            _process = proc;
            proc.BeginOutputReadLine();
            proc.BeginErrorReadLine();
            SetStatus(configuredRemoteUrl, "Permanent tunnel starting...");
            return true;
        }
        catch (Exception ex)
        {
            SetStatus(configuredRemoteUrl, $"Tunnel error: {ex.Message}");
            return false;
        }
    }

    private void HandleNamedOutput(string? line, string? configuredRemoteUrl)
    {
        if (string.IsNullOrWhiteSpace(line)) return;
        if (line.Contains("Registered tunnel connection", StringComparison.OrdinalIgnoreCase))
        {
            SetStatus(configuredRemoteUrl, "Permanent remote online (WSS)");
        }
    }

    public bool StartQuickTunnel()
    {
        Stop();

        var exe = FindCloudflaredPath();
        if (exe == null)
        {
            SetStatus(null, "cloudflared.exe not found");
            return false;
        }

        try
        {
            // Isolated empty config so cloudflared never inherits an existing ~/.cloudflared/config.yml
            var emptyCfg = Path.Combine(Path.GetTempPath(), "pctempagent_cloudflared_empty.yml");
            File.WriteAllText(emptyCfg, "# isolated quick tunnel config\n");

            var psi = new ProcessStartInfo(exe, $"tunnel --config \"{emptyCfg}\" --no-autoupdate --url http://127.0.0.1:{_localPort}")
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true
            };

            var gen = Interlocked.Increment(ref _generation);
            var proc = new Process { StartInfo = psi, EnableRaisingEvents = true };
            proc.OutputDataReceived += (_, e) => { if (gen == Volatile.Read(ref _generation)) HandleOutputLine(e.Data); };
            proc.ErrorDataReceived += (_, e) => { if (gen == Volatile.Read(ref _generation)) HandleOutputLine(e.Data); };
            proc.Exited += (_, _) =>
            {
                if (!_disposed && gen == Volatile.Read(ref _generation))
                {
                    SetStatus(null, "Tunnel stopped");
                }
            };

            if (!proc.Start())
            {
                SetStatus(null, "Failed to start cloudflared");
                return false;
            }

            _process = proc;
            proc.BeginOutputReadLine();
            proc.BeginErrorReadLine();
            SetStatus(null, "Starting remote tunnel...");
            return true;
        }
        catch (Exception ex)
        {
            SetStatus(null, $"Tunnel error: {ex.Message}");
            return false;
        }
    }

    private void HandleOutputLine(string? line)
    {
        if (string.IsNullOrWhiteSpace(line)) return;
        var match = TryCloudflareRegex().Match(line);
        if (match.Success)
        {
            var wss = match.Value.Replace("https://", "wss://", StringComparison.OrdinalIgnoreCase);
            SetStatus(wss, "Remote online (WSS)");
        }
    }

    private void SetStatus(string? url, string status)
    {
        PublicUrl = url;
        Status = status;
        OnStatusChanged?.Invoke(url, status);
    }

    public void Stop()
    {
        var proc = _process;
        _process = null;
        if (proc != null)
        {
            try
            {
                if (!proc.HasExited)
                {
                    proc.Kill(entireProcessTree: true);
                }
            }
            catch
            {
                // Best effort cleanup
            }
            finally
            {
                proc.Dispose();
            }
        }
        SetStatus(null, "Stopped");
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        Stop();
    }
}
