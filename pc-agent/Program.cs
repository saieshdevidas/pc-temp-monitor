using System.Text.Json;

namespace PcTempAgent;

internal static class Program
{
    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Contains("--dump-metrics", StringComparer.OrdinalIgnoreCase))
        {
            using var mon = new HardwareMonitorService();
            _ = mon.Read();
            Thread.Sleep(1000);
            var snap = mon.Read();
            var json = JsonSerializer.Serialize(snap, new JsonSerializerOptions { WriteIndented = true });
            var outIdx = Array.IndexOf(args, "--out");
            if (outIdx >= 0 && outIdx + 1 < args.Length)
            {
                File.WriteAllText(args[outIdx + 1], json);
            }
            else
            {
                Console.WriteLine(json);
            }
            return 0;
        }

        using var mutex = new Mutex(true, @"Global\PcTempAgent_SingleInstance", out bool isNew);
        if (!isNew)
        {
            return 0;
        }

        ApplicationConfiguration.Initialize();

        bool startMinimized = args.Contains("--minimized", StringComparer.OrdinalIgnoreCase);
        bool noTunnel = args.Contains("--no-tunnel", StringComparer.OrdinalIgnoreCase);
        var config = PairingConfig.LoadOrCreate();

        using var monitor = new HardwareMonitorService();
        using var tunnel = new RemoteTunnelManager(config.Port);
        using var server = new TelemetryServer(config, monitor)
        {
            ActiveRemoteUrlProvider = () => tunnel.PublicUrl
        };
        server.Start();

        if (!noTunnel && config.AutoStartTunnel)
        {
            tunnel.StartTunnel(config.RemoteUrl);
        }

        using var form = new TrayForm(config, server, tunnel, startMinimized);
        Application.Run(form);
        return 0;
    }
}
