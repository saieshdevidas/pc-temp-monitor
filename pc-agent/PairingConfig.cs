using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text.Json;

namespace PcTempAgent;

public sealed class PairingConfig
{
    public string Token { get; set; } = GenerateToken();
    public int Port { get; set; } = 8765;
    public string? RemoteUrl { get; set; }
    public bool AutoStartTunnel { get; set; } = true;

    private static readonly string ConfigDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "PcTempAgent");

    private static readonly string ConfigPath = Path.Combine(ConfigDir, "config.json");

    public static string GenerateToken()
    {
        Span<byte> bytes = stackalloc byte[24];
        RandomNumberGenerator.Fill(bytes);
        return Convert.ToHexString(bytes).ToLowerInvariant();
    }

    public static PairingConfig LoadOrCreate()
    {
        if (File.Exists(ConfigPath))
        {
            try
            {
                var json = File.ReadAllText(ConfigPath);
                var cfg = JsonSerializer.Deserialize<PairingConfig>(json);
                if (cfg != null && !string.IsNullOrWhiteSpace(cfg.Token) && cfg.Port is >= 1024 and <= 65535)
                {
                    return cfg;
                }
            }
            catch (JsonException)
            {
                // Corrupt JSON: regenerate below
            }
            catch
            {
                // Transient read failure (e.g. locked file): do NOT silently rotate token on disk
                return new PairingConfig();
            }
        }

        var fresh = new PairingConfig();
        fresh.Save();
        return fresh;
    }

    public void Save()
    {
        try
        {
            Directory.CreateDirectory(ConfigDir);
            var json = JsonSerializer.Serialize(this, new JsonSerializerOptions { WriteIndented = true });
            var tmp = ConfigPath + ".tmp";
            File.WriteAllText(tmp, json);
            File.Move(tmp, ConfigPath, overwrite: true);
        }
        catch
        {
            // Ignore write errors on read-only environments
        }
    }

    public void RegenerateToken()
    {
        Token = GenerateToken();
        Save();
    }

    public static string GetBestLocalIp()
    {
        var candidates = new List<(int Score, string Ip)>();

        foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up) continue;
            if (ni.NetworkInterfaceType is NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel) continue;

            var nameLower = (ni.Name + " " + ni.Description).ToLowerInvariant();
            if (nameLower.Contains("virtual") || nameLower.Contains("vmware") ||
                nameLower.Contains("hyper-v") || nameLower.Contains("wsl") ||
                nameLower.Contains("vethernet") || nameLower.Contains("loopback") ||
                nameLower.Contains("bluetooth"))
            {
                continue;
            }

            var props = ni.GetIPProperties();
            bool hasGateway = props.GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.Any.Equals(g.Address));

            foreach (var ua in props.UnicastAddresses)
            {
                if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                var ip = ua.Address.ToString();
                if (ip.StartsWith("127.") || ip.StartsWith("169.254.")) continue;

                int score = 0;
                if (hasGateway) score += 50;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Wireless80211) score += 30;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Ethernet) score += 25;
                if (ip.StartsWith("192.168.")) score += 20;
                else if (ip.StartsWith("10.")) score += 15;
                else if (ip.StartsWith("172.")) score += 5;

                candidates.Add((score, ip));
            }
        }

        if (candidates.Count > 0)
        {
            return candidates.OrderByDescending(c => c.Score).First().Ip;
        }

        return "127.0.0.1";
    }

    public string BuildPairingPayload(string? ipOverride = null, string? activeRemoteUrl = null)
    {
        var remote = !string.IsNullOrWhiteSpace(activeRemoteUrl) ? activeRemoteUrl : RemoteUrl;
        var payload = new
        {
            ip = ipOverride ?? GetBestLocalIp(),
            port = Port,
            remote_url = string.IsNullOrWhiteSpace(remote) ? null : remote.TrimEnd('/'),
            token = Token,
            name = Environment.MachineName
        };
        return JsonSerializer.Serialize(payload);
    }
}
