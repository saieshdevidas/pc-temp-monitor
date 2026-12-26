using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.InteropServices;
using QRCoder;

namespace PcTempAgent;

public sealed class TrayForm : Form
{
    private static readonly Color BgOuter = Color.FromArgb(8, 10, 14);
    private static readonly Color BgPanel = Color.FromArgb(14, 18, 28);
    private static readonly Color BgDialWell = Color.FromArgb(6, 8, 12);
    private static readonly Color BgControl = Color.FromArgb(24, 31, 46);
    private static readonly Color BgControlHover = Color.FromArgb(35, 45, 66);
    private static readonly Color Hairline = Color.FromArgb(40, 52, 74);
    private static readonly Color InkPrimary = Color.FromArgb(240, 245, 255);
    private static readonly Color InkMuted = Color.FromArgb(132, 148, 174);
    private static readonly Color AccentBlue = Color.FromArgb(56, 152, 255);
    private static readonly Color AccentBlueGlow = Color.FromArgb(90, 56, 152, 255);
    private static readonly Color CoolColor = Color.FromArgb(52, 211, 153);
    private static readonly Color WarmColor = Color.FromArgb(245, 158, 11);
    private static readonly Color HotColor = Color.FromArgb(244, 63, 94);

    [DllImport("user32.dll")]
    private static extern bool ReleaseCapture();

    [DllImport("user32.dll")]
    private static extern nint SendMessage(nint hWnd, int msg, int wParam, int lParam);

    private readonly PairingConfig _config;
    private readonly TelemetryServer _server;
    private readonly RemoteTunnelManager _tunnel;
    private readonly NotifyIcon _trayIcon;
    private readonly bool _startMinimized;

    private TelemetrySnapshot _latest;
    private int _clientCount;
    private bool _showQr;
    private bool _reallyExiting;
    private Image? _qrImage;
    private string _endpointLine = "";

    private readonly Panel _cockpit;
    private readonly CheckBox _chkAutoStart = new();
    private readonly Button _btnViewToggle;
    private readonly Button _btnTunnel;
    private readonly Button _btnCopy;
    private readonly Button _btnRegen;
    private readonly Button _btnMin;
    private readonly Button _btnClose;
    private readonly PictureBox _qrBox = new();
    private readonly Label _lblEndpoint = new();

    public TrayForm(PairingConfig config, TelemetryServer server, RemoteTunnelManager tunnel, bool startMinimized)
    {
        _config = config;
        _server = server;
        _tunnel = tunnel;
        _startMinimized = startMinimized;
        _latest = server.Latest;
        _clientCount = server.ClientCount;

        Text = "PC Temp Monitor";
        Size = new Size(820, 456);
        FormBorderStyle = FormBorderStyle.None;
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = BgOuter;
        ForeColor = InkPrimary;
        DoubleBuffered = true;
        Font = new Font("Segoe UI", 9f, FontStyle.Regular);
        Icon = Icon.ExtractAssociatedIcon(Environment.ProcessPath ?? Application.ExecutablePath) ?? CreateTrayIcon();
        ApplyRoundedRegion();

        _cockpit = new DoubleBufferedPanel
        {
            Dock = DockStyle.Fill,
            BackColor = BgOuter
        };
        _cockpit.Paint += PaintCockpit;
        _cockpit.MouseDown += (_, e) =>
        {
            if (e.Button == MouseButtons.Left && e.Y < 52)
            {
                ReleaseCapture();
                SendMessage(Handle, 0xA1, 0x2, 0);
            }
        };
        Controls.Add(_cockpit);

        // Top window buttons
        _btnMin = MakeFlatButton("–", 740, 12, 32, 26);
        _btnMin.Font = new Font("Segoe UI", 11f, FontStyle.Bold);
        _btnMin.Click += (_, _) => HideToTray();

        _btnClose = MakeFlatButton("×", 776, 12, 32, 26);
        _btnClose.Font = new Font("Segoe UI", 12f, FontStyle.Bold);
        _btnClose.Click += (_, _) => HideToTray();

        _btnTunnel = MakeFlatButton(_tunnel.IsRunning ? "Stop Tunnel" : "Start Tunnel", 614, 12, 114, 26);
        _btnTunnel.Click += async (_, _) =>
        {
            if (_tunnel.IsRunning)
            {
                _tunnel.Stop();
            }
            else if (RemoteTunnelManager.FindCloudflaredPath() == null)
            {
                await PromptAndInstallCloudflaredAsync();
            }
            else
            {
                _tunnel.StartTunnel(_config.RemoteUrl);
            }
        };

        // QR overlay controls (shown inside center console when _showQr is true)
        _qrBox.Location = new Point(320, 102);
        _qrBox.Size = new Size(180, 180);
        _qrBox.SizeMode = PictureBoxSizeMode.Zoom;
        _qrBox.BackColor = Color.White;
        _qrBox.Visible = false;

        _lblEndpoint.Location = new Point(282, 290);
        _lblEndpoint.Size = new Size(256, 46);
        _lblEndpoint.TextAlign = ContentAlignment.TopCenter;
        _lblEndpoint.ForeColor = InkMuted;
        _lblEndpoint.BackColor = Color.Transparent;
        _lblEndpoint.Font = new Font("Consolas", 7.8f);
        _lblEndpoint.Visible = false;

        // Bottom strip controls
        bool updatingAutoStart = false;
        _chkAutoStart.Text = "Auto-start elevated";
        _chkAutoStart.Location = new Point(28, 412);
        _chkAutoStart.AutoSize = true;
        _chkAutoStart.ForeColor = InkMuted;
        _chkAutoStart.BackColor = BgOuter;
        _chkAutoStart.Checked = StartupHelper.IsEnabled();
        _chkAutoStart.CheckedChanged += (_, _) =>
        {
            if (updatingAutoStart) return;
            if (!StartupHelper.SetEnabled(_chkAutoStart.Checked))
            {
                updatingAutoStart = true;
                _chkAutoStart.Checked = StartupHelper.IsEnabled();
                updatingAutoStart = false;
                MessageBox.Show("Failed to update scheduled task.", "PC Temp Monitor",
                    MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
        };

        _btnViewToggle = MakeFlatButton("Pair QR", 352, 408, 116, 30);
        _btnViewToggle.FlatAppearance.BorderColor = AccentBlue;
        _btnViewToggle.Click += (_, _) => ToggleQrView();

        _btnCopy = MakeFlatButton("Copy JSON", 584, 408, 100, 30);
        _btnCopy.Click += (_, _) =>
        {
            Clipboard.SetText(_config.BuildPairingPayload(activeRemoteUrl: _tunnel.PublicUrl));
            _trayIcon?.ShowBalloonTip(1500, "Copied", "Pairing payload copied to clipboard.", ToolTipIcon.Info);
        };

        _btnRegen = MakeFlatButton("New Token", 692, 408, 100, 30);
        _btnRegen.Click += (_, _) =>
        {
            _config.RegenerateToken();
            _server.DisconnectAllClients();
            RenderQr();
            if (!_showQr) ToggleQrView();
        };

        _cockpit.Controls.AddRange([_btnTunnel, _btnMin, _btnClose, _qrBox, _lblEndpoint, _chkAutoStart, _btnViewToggle, _btnCopy, _btnRegen]);

        RenderQr();

        _trayIcon = new NotifyIcon
        {
            Icon = Icon,
            Text = "PC Temp Monitor",
            Visible = true,
            ContextMenuStrip = BuildTrayMenu()
        };
        _trayIcon.DoubleClick += (_, _) => RestoreWindow();

        _server.OnSnapshot += snap =>
        {
            if (IsHandleCreated && !IsDisposed)
                BeginInvoke(() =>
                {
                    _latest = snap;
                    var tip = $"CPU {Fmt(snap.CpuTemp, "°C")} | GPU {Fmt(snap.GpuTemp, "°C")}";
                    _trayIcon.Text = tip.Length > 63 ? tip[..63] : tip;
                    _cockpit.Invalidate();
                });
        };
        _server.OnClientCountChanged += count =>
        {
            if (IsHandleCreated && !IsDisposed)
                BeginInvoke(() =>
                {
                    _clientCount = count;
                    _cockpit.Invalidate();
                });
        };
        _tunnel.OnStatusChanged += (_, _) =>
        {
            if (IsHandleCreated && !IsDisposed)
                BeginInvoke(() =>
                {
                    _btnTunnel.Text = _tunnel.IsRunning ? "Stop Tunnel" : "Start Tunnel";
                    RenderQr();
                    _cockpit.Invalidate();
                });
        };

        if (_startMinimized)
        {
            WindowState = FormWindowState.Minimized;
            ShowInTaskbar = false;
        }
        else if (RemoteTunnelManager.FindCloudflaredPath() == null)
        {
            Shown += async (_, _) => await PromptFirstRunRemoteSetupAsync();
        }
    }

    private async Task PromptFirstRunRemoteSetupAsync()
    {
        var flagPath = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            "PcTempAgent",
            "onboarding_shown.flag");
        if (File.Exists(flagPath)) return;

        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(flagPath)!);
            File.WriteAllText(flagPath, DateTime.UtcNow.ToString("O"));
        }
        catch { }

        await PromptAndInstallCloudflaredAsync();
    }

    private async Task PromptAndInstallCloudflaredAsync()
    {
        var msg =
            "Choose how to connect your phone:\n\n" +
            "• YES — Enable Temporary Remote Access (Recommended for 4G/5G):\n" +
            "  Downloads official Cloudflare Tunnel (cloudflared.exe, ~35 MB) from GitHub\n" +
            "  into %AppData%\\PcTempAgent\\cloudflared.exe.\n" +
            "  No account or router setup needed. Uses encrypted HTTPS/WSS.\n" +
            "  Note: The temporary trycloudflare.com URL resets when your PC restarts\n" +
            "  (just re-scan the QR code).\n\n" +
            "• NO — Stay on Local Wi-Fi only (no extra download).";

        var choice = MessageBox.Show(
            this,
            msg,
            "PC Temp Monitor — Remote Access Setup",
            MessageBoxButtons.YesNo,
            MessageBoxIcon.Information);

        if (choice != DialogResult.Yes) return;

        _btnTunnel.Enabled = false;
        _btnTunnel.Text = "Downloading...";
        var (ok, err) = await _tunnel.EnsureCloudflaredInstalledAsync(status =>
        {
            if (IsHandleCreated && !IsDisposed)
                BeginInvoke(() =>
                {
                    _btnTunnel.Text = status.Contains('%') ? status.Split('(')[1].TrimEnd('.', ')') : "Downloading";
                    _cockpit.Invalidate();
                });
        });
        _btnTunnel.Enabled = true;

        if (!ok)
        {
            _btnTunnel.Text = "Start Tunnel";
            MessageBox.Show(
                this,
                $"Could not download cloudflared.exe:\n{err}\n\nYou can still use Local Wi-Fi or retry Start Tunnel later.",
                "Remote Setup Failed",
                MessageBoxButtons.OK,
                MessageBoxIcon.Warning);
            return;
        }

        _tunnel.StartTunnel(_config.RemoteUrl);
        _btnTunnel.Text = _tunnel.IsRunning ? "Stop Tunnel" : "Start Tunnel";
        MessageBox.Show(
            this,
            "Cloudflare Tunnel installed.\n\nClick 'Pair QR' at the bottom and scan the QR code with your Android app to connect from anywhere.",
            "Remote Access Ready",
            MessageBoxButtons.OK,
            MessageBoxIcon.Information);
    }

    private void ToggleQrView()
    {
        _showQr = !_showQr;
        _qrBox.Visible = _showQr;
        _lblEndpoint.Visible = _showQr;
        _btnViewToggle.Text = _showQr ? "Telemetry" : "Pair QR";
        _cockpit.Invalidate();
    }

    private void ApplyRoundedRegion()
    {
        using var path = RoundedRect(new Rectangle(0, 0, Width, Height), 26);
        Region = new Region(path);
    }

    private void PaintCockpit(object? sender, PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

        // Subtle radial cockpit background wash
        using (var bgPath = RoundedRect(new Rectangle(0, 0, Width - 1, Height - 1), 26))
        {
            using var bgBrush = new LinearGradientBrush(
                new Rectangle(0, 0, Width, Height),
                Color.FromArgb(13, 18, 30),
                Color.FromArgb(7, 9, 13),
                90f);
            g.FillPath(bgBrush, bgPath);

            // Center glowing console band inspired by cockpit reference
            using var midBrush = new LinearGradientBrush(
                new Rectangle(252, 48, 316, 344),
                Color.FromArgb(20, 32, 54),
                Color.FromArgb(10, 15, 25),
                90f);
            using var midPath = RoundedRect(new Rectangle(258, 56, 304, 336), 18);
            g.FillPath(midBrush, midPath);
            using var midBorder = new Pen(Color.FromArgb(44, 68, 108), 1.2f);
            g.DrawPath(midBorder, midPath);

            // Outer bezel rim
            using var rimPen = new Pen(Color.FromArgb(48, 72, 110), 1.5f);
            g.DrawPath(rimPen, bgPath);
        }

        // Top bar title + live status
        using (var titleFont = new Font("Segoe UI", 11.5f, FontStyle.Bold))
        using (var subFont = new Font("Segoe UI", 8.2f, FontStyle.Regular))
        using (var titleBrush = new SolidBrush(InkPrimary))
        using (var mutedBrush = new SolidBrush(InkMuted))
        using (var blueBrush = new SolidBrush(AccentBlue))
        {
            g.DrawString("PC Temp Monitor", titleFont, titleBrush, 28, 14);
            var connText = _clientCount == 1 ? "1 client" : $"{_clientCount} clients";
            var dotColor = _clientCount > 0 ? CoolColor : InkMuted;
            using (var dotBrush = new SolidBrush(dotColor))
                g.FillEllipse(dotBrush, 174, 21, 7, 7);
            g.DrawString(connText, subFont, mutedBrush, 186, 17);

            // Remote status label left of tunnel button
            var remText = $"Remote: {_tunnel.Status}";
            var remSize = g.MeasureString(remText, subFont);
            g.DrawString(remText, subFont, _tunnel.IsRunning ? blueBrush : mutedBrush, 606 - remSize.Width, 17);
        }

        // Left Dial: GPU
        var gpuCenter = new PointF(132, 206);
        DrawDial(
            g,
            center: gpuCenter,
            radius: 104f,
            label: "GPU",
            value: _latest.GpuTemp,
            maxValue: 100.0,
            unit: "°C",
            subText: _latest.GpuUsage.HasValue ? $"LOAD {_latest.GpuUsage:0}%" : "LOAD --",
            accent: DialColor(_latest.GpuTemp, AccentBlue)
        );
        DrawSegmentedArc(
            g,
            center: gpuCenter,
            radius: 122f,
            label: "GPU PWR",
            valueText: _latest.GpuPowerW.HasValue ? $"{_latest.GpuPowerW:0} W" : "--",
            fraction: _latest.GpuPowerW.HasValue ? Math.Clamp(_latest.GpuPowerW.Value / 350.0, 0, 1) : 0,
            accent: AccentBlue
        );

        // Right Dial: CPU
        var cpuCenter = new PointF(688, 206);
        DrawDial(
            g,
            center: cpuCenter,
            radius: 104f,
            label: "CPU",
            value: _latest.CpuTemp,
            maxValue: 100.0,
            unit: "°C",
            subText: _latest.CpuUsage.HasValue ? $"LOAD {_latest.CpuUsage:0}%" : "LOAD --",
            accent: DialColor(_latest.CpuTemp, AccentBlue)
        );
        DrawSegmentedArc(
            g,
            center: cpuCenter,
            radius: 122f,
            label: "MEMORY",
            valueText: _latest.RamUsagePercent.HasValue ? $"{_latest.RamUsagePercent:0}%" : "--",
            fraction: _latest.RamUsagePercent.HasValue ? Math.Clamp(_latest.RamUsagePercent.Value / 100.0, 0, 1) : 0,
            accent: CoolColor
        );

        // Center Console header
        using (var secFont = new Font("Segoe UI", 8.5f, FontStyle.Bold))
        using (var blueBrush = new SolidBrush(AccentBlue))
        {
            var hdr = _showQr ? "SCAN TO PAIR ANDROID APP" : "LIVE TELEMETRY";
            var sz = g.MeasureString(hdr, secFont);
            g.DrawString(hdr, secFont, blueBrush, 410 - sz.Width / 2f, 70);
        }

        if (!_showQr)
        {
            DrawCenterTelemetryBars(g);
        }
    }

    private void DrawCenterTelemetryBars(Graphics g)
    {
        float x = 282f;
        float w = 256f;
        float y = 104f;
        float gap = 46f;

        var vramText = _latest.VramUsedMb.HasValue && _latest.VramTotalMb.HasValue
            ? $"{_latest.VramUsedMb / 1024.0:0.1} / {_latest.VramTotalMb / 1024.0:0} GB"
            : _latest.VramUsedMb.HasValue ? $"{_latest.VramUsedMb:0} MB" : "--";
        var vramFrac = _latest.VramUsedMb.HasValue && _latest.VramTotalMb is > 0
            ? Math.Clamp(_latest.VramUsedMb.Value / _latest.VramTotalMb.Value, 0, 1) : 0;

        var ramText = _latest.RamUsedGb.HasValue && _latest.RamTotalGb.HasValue
            ? $"{_latest.RamUsedGb:0.1} / {_latest.RamTotalGb:0} GB"
            : _latest.RamUsagePercent.HasValue ? $"{_latest.RamUsagePercent:0}%" : "--";
        var ramFrac = _latest.RamUsagePercent.HasValue ? Math.Clamp(_latest.RamUsagePercent.Value / 100.0, 0, 1) : 0;

        DrawBarRow(g, x, y + gap * 0, w, "GPU HOTSPOT",
            _latest.GpuHotspot.HasValue ? $"{_latest.GpuHotspot:0}°C" : "--",
            _latest.GpuHotspot.HasValue ? Math.Clamp(_latest.GpuHotspot.Value / 110.0, 0, 1) : 0,
            DialColor(_latest.GpuHotspot, AccentBlue));

        DrawBarRow(g, x, y + gap * 1, w, "VRAM USAGE", vramText, vramFrac, AccentBlue);
        DrawBarRow(g, x, y + gap * 2, w, "SYSTEM RAM", ramText, ramFrac, CoolColor);

        DrawBarRow(g, x, y + gap * 3, w, "CPU FAN",
            _latest.CpuFanRpm.HasValue ? $"{_latest.CpuFanRpm} RPM" : "--",
            _latest.CpuFanRpm.HasValue ? Math.Clamp(_latest.CpuFanRpm.Value / 3000.0, 0, 1) : 0,
            Color.FromArgb(148, 163, 184));

        DrawBarRow(g, x, y + gap * 4, w, "GPU FAN",
            _latest.GpuFanRpm.HasValue ? $"{_latest.GpuFanRpm} RPM" : "--",
            _latest.GpuFanRpm.HasValue ? Math.Clamp(_latest.GpuFanRpm.Value / 3200.0, 0, 1) : 0,
            Color.FromArgb(148, 163, 184));

        DrawBarRow(g, x, y + gap * 5, w, "CASE FAN",
            _latest.CaseFanRpm.HasValue ? $"{_latest.CaseFanRpm} RPM" : "--",
            _latest.CaseFanRpm.HasValue ? Math.Clamp(_latest.CaseFanRpm.Value / 2800.0, 0, 1) : 0,
            Color.FromArgb(148, 163, 184));
    }

    private static void DrawBarRow(Graphics g, float x, float y, float w, string label, string value, double fraction, Color color)
    {
        using var lblFont = new Font("Segoe UI", 7.6f, FontStyle.Regular);
        using var valFont = new Font("Consolas", 8.8f, FontStyle.Bold);
        using var muted = new SolidBrush(InkMuted);
        using var white = new SolidBrush(InkPrimary);
        using var track = new SolidBrush(Color.FromArgb(24, 34, 52));
        using var fill = new SolidBrush(color);

        g.DrawString(label, lblFont, muted, x, y);
        var vz = g.MeasureString(value, valFont);
        g.DrawString(value, valFont, white, x + w - vz.Width, y - 1);

        var barRect = new RectangleF(x, y + 20, w, 7);
        using var trackPath = RoundedRect(Rectangle.Round(barRect), 3);
        g.FillPath(track, trackPath);

        if (fraction > 0.01)
        {
            var fw = Math.Max(6f, (float)(w * fraction));
            using var fillPath = RoundedRect(new Rectangle((int)x, (int)(y + 20), (int)fw, 7), 3);
            g.FillPath(fill, fillPath);
        }
    }

    private static void DrawDial(
        Graphics g,
        PointF center,
        float radius,
        string label,
        double? value,
        double maxValue,
        string unit,
        string subText,
        Color accent)
    {
        var rect = new RectangleF(center.X - radius, center.Y - radius, radius * 2, radius * 2);

        // Soft outer ring glow
        using (var glowPen = new Pen(Color.FromArgb(55, accent), 10f))
            g.DrawArc(glowPen, rect.X - 3, rect.Y - 3, rect.Width + 6, rect.Height + 6, 135f, 270f);

        // Dark recessed well
        using (var wellBrush = new SolidBrush(BgDialWell))
            g.FillEllipse(wellBrush, rect);

        // Outer metallic ring
        using (var ringPen = new Pen(Color.FromArgb(58, 76, 106), 2f))
            g.DrawEllipse(ringPen, rect);

        // Track arc
        using (var trackPen = new Pen(Color.FromArgb(26, 36, 54), 6f) { StartCap = LineCap.Round, EndCap = LineCap.Round })
            g.DrawArc(trackPen, rect.X + 8, rect.Y + 8, rect.Width - 16, rect.Height - 16, 135f, 270f);

        // Active sweep arc
        double frac = value.HasValue ? Math.Clamp(value.Value / maxValue, 0, 1) : 0;
        if (frac > 0.005)
        {
            float sweep = (float)(270.0 * frac);
            using var arcPen = new Pen(accent, 6f) { StartCap = LineCap.Round, EndCap = LineCap.Round };
            g.DrawArc(arcPen, rect.X + 8, rect.Y + 8, rect.Width - 16, rect.Height - 16, 135f, sweep);
        }

        // Precision tick marks (0..100 step 5, major every 20)
        using (var minorPen = new Pen(Color.FromArgb(90, 110, 140), 1f))
        using (var majorPen = new Pen(InkPrimary, 1.8f))
        using (var tickFont = new Font("Segoe UI", 6.8f, FontStyle.Regular))
        using (var tickBrush = new SolidBrush(InkMuted))
        {
            for (int i = 0; i <= 20; i++)
            {
                double deg = 135.0 + (270.0 * i / 20.0);
                double rad = deg * Math.PI / 180.0;
                bool major = i % 4 == 0;
                float rOuter = radius - 14f;
                float rInner = major ? rOuter - 11f : rOuter - 6f;
                var p1 = new PointF(center.X + (float)Math.Cos(rad) * rInner, center.Y + (float)Math.Sin(rad) * rInner);
                var p2 = new PointF(center.X + (float)Math.Cos(rad) * rOuter, center.Y + (float)Math.Sin(rad) * rOuter);
                g.DrawLine(major ? majorPen : minorPen, p1, p2);

                if (major)
                {
                    var txt = $"{i * 5}";
                    var sz = g.MeasureString(txt, tickFont);
                    float rLbl = rInner - 11f;
                    g.DrawString(txt, tickFont, tickBrush,
                        center.X + (float)Math.Cos(rad) * rLbl - sz.Width / 2f,
                        center.Y + (float)Math.Sin(rad) * rLbl - sz.Height / 2f);
                }
            }
        }

        // Center readout
        using (var lblFont = new Font("Segoe UI", 9.5f, FontStyle.Bold))
        using (var valFont = new Font("Consolas", 28f, FontStyle.Bold))
        using (var unitFont = new Font("Segoe UI", 8.5f, FontStyle.Regular))
        using (var muted = new SolidBrush(InkMuted))
        using (var white = new SolidBrush(value.HasValue ? accent : InkPrimary))
        {
            var lz = g.MeasureString(label, lblFont);
            g.DrawString(label, lblFont, muted, center.X - lz.Width / 2f, center.Y - 46f);

            var mainTxt = value.HasValue ? $"{value.Value:0}" : "--";
            var vz = g.MeasureString(mainTxt, valFont);
            g.DrawString(mainTxt, valFont, white, center.X - vz.Width / 2f - 5f, center.Y - 24f);
            if (value.HasValue)
                g.DrawString(unit, unitFont, muted, center.X + vz.Width / 2f - 8f, center.Y - 12f);

            var sz = g.MeasureString(subText, unitFont);
            g.DrawString(subText, unitFont, muted, center.X - sz.Width / 2f, center.Y + 26f);
        }
    }

    private static void DrawSegmentedArc(
        Graphics g,
        PointF center,
        float radius,
        string label,
        string valueText,
        double fraction,
        Color accent)
    {
        int segments = 12;
        int active = (int)Math.Round(Math.Clamp(fraction, 0, 1) * segments);
        float startAngle = 118f;
        float totalSweep = -56f;
        float step = totalSweep / segments;

        for (int i = 0; i < segments; i++)
        {
            using var pen = new Pen(i < active ? accent : Color.FromArgb(30, 40, 58), 5f);
            var rect = new RectangleF(center.X - radius, center.Y - radius, radius * 2, radius * 2);
            g.DrawArc(pen, rect, startAngle + i * step, step * 0.72f);
        }

        using var lblFont = new Font("Segoe UI", 7.2f, FontStyle.Regular);
        using var valFont = new Font("Consolas", 13.5f, FontStyle.Bold);
        using var muted = new SolidBrush(InkMuted);
        using var white = new SolidBrush(InkPrimary);

        var lz = g.MeasureString(label, lblFont);
        g.DrawString(label, lblFont, muted, center.X - lz.Width / 2f, center.Y + radius + 12f);
        var vz = g.MeasureString(valueText, valFont);
        g.DrawString(valueText, valFont, white, center.X - vz.Width / 2f, center.Y + radius + 24f);
    }

    private static GraphicsPath RoundedRect(Rectangle bounds, int radius)
    {
        int d = radius * 2;
        var path = new GraphicsPath();
        path.AddArc(bounds.X, bounds.Y, d, d, 180, 90);
        path.AddArc(bounds.Right - d, bounds.Y, d, d, 270, 90);
        path.AddArc(bounds.Right - d, bounds.Bottom - d, d, d, 0, 90);
        path.AddArc(bounds.X, bounds.Bottom - d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }

    private static Button MakeFlatButton(string text, int x, int y, int w, int h)
    {
        var btn = new Button
        {
            Text = text,
            Location = new Point(x, y),
            Size = new Size(w, h),
            FlatStyle = FlatStyle.Flat,
            BackColor = BgControl,
            ForeColor = InkPrimary,
            Cursor = Cursors.Hand,
            Font = new Font("Segoe UI", 8.2f, FontStyle.Bold)
        };
        btn.FlatAppearance.BorderColor = Hairline;
        btn.FlatAppearance.MouseOverBackColor = BgControlHover;
        return btn;
    }

    private ContextMenuStrip BuildTrayMenu()
    {
        var menu = new ContextMenuStrip();
        menu.Items.Add("Open monitor", null, (_, _) => RestoreWindow());
        menu.Items.Add("Copy pairing JSON", null, (_, _) =>
            Clipboard.SetText(_config.BuildPairingPayload(activeRemoteUrl: _tunnel.PublicUrl)));
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Exit", null, (_, _) =>
        {
            _reallyExiting = true;
            _trayIcon.Visible = false;
            Close();
        });
        return menu;
    }

    private void RenderQr()
    {
        var ip = PairingConfig.GetBestLocalIp();
        var remote = _tunnel.PublicUrl ?? _config.RemoteUrl;
        var payload = _config.BuildPairingPayload(ip, remote);
        var remoteLine = !string.IsNullOrWhiteSpace(remote) ? remote : "(LAN only)";
        _endpointLine = $"{remoteLine}\nLAN {ip}:{_config.Port}  •  token {_config.Token[..8]}…";
        _lblEndpoint.Text = _endpointLine;

        using var generator = new QRCodeGenerator();
        using var data = generator.CreateQrCode(payload, QRCodeGenerator.ECCLevel.M);
        using var qr = new QRCode(data);
        var old = _qrImage;
        _qrImage = qr.GetGraphic(8);
        _qrBox.Image = _qrImage;
        old?.Dispose();
    }

    private static string Fmt(double? v, string unit) => v.HasValue ? $"{v.Value:0.#}{unit}" : "--";

    private static Color DialColor(double? tempC, Color normal) => tempC switch
    {
        >= 80 => HotColor,
        >= 68 => WarmColor,
        _ => normal
    };

    private void HideToTray()
    {
        Hide();
        ShowInTaskbar = false;
    }

    private void RestoreWindow()
    {
        ShowInTaskbar = true;
        Show();
        WindowState = FormWindowState.Normal;
        Activate();
    }

    protected override void SetVisibleCore(bool value)
    {
        if (_startMinimized && !IsHandleCreated && !Visible)
        {
            base.SetVisibleCore(false);
            CreateHandle();
            return;
        }
        base.SetVisibleCore(value);
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        if (!_reallyExiting && e.CloseReason == CloseReason.UserClosing)
        {
            e.Cancel = true;
            HideToTray();
            return;
        }
        _qrImage?.Dispose();
        _trayIcon.Visible = false;
        _trayIcon.Dispose();
        base.OnFormClosing(e);
    }

    private static Icon CreateTrayIcon()
    {
        using var bmp = new Bitmap(32, 32);
        using (var g = Graphics.FromImage(bmp))
        {
            g.Clear(Color.Transparent);
            using var bg = new SolidBrush(BgPanel);
            g.FillEllipse(bg, 1, 1, 30, 30);
            using var pen = new Pen(AccentBlue, 3f);
            g.DrawArc(pen, 5, 5, 22, 22, 135, 270);
            using var dot = new SolidBrush(AccentBlue);
            g.FillEllipse(dot, 13, 13, 6, 6);
        }
        return Icon.FromHandle(bmp.GetHicon());
    }

    private sealed class DoubleBufferedPanel : Panel
    {
        public DoubleBufferedPanel() => DoubleBuffered = true;
    }
}
