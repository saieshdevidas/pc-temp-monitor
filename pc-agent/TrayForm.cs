using QRCoder;

namespace PcTempAgent;

public sealed class TrayForm : Form
{
    private readonly PairingConfig _config;
    private readonly TelemetryServer _server;
    private readonly RemoteTunnelManager _tunnel;
    private readonly NotifyIcon _trayIcon;
    private readonly bool _startMinimized;

    private readonly Label _lblCpuVal = new();
    private readonly Label _lblGpuVal = new();
    private readonly Label _lblVramVal = new();
    private readonly Label _lblRamVal = new();
    private readonly Label _lblStatus = new();
    private readonly Label _lblRemote = new();
    private readonly Label _lblEndpoint = new();
    private readonly PictureBox _qrBox = new();
    private readonly CheckBox _chkAutoStart = new();
    private readonly Button _btnTunnel = new();

    private bool _reallyExiting;

    public TrayForm(PairingConfig config, TelemetryServer server, RemoteTunnelManager tunnel, bool startMinimized)
    {
        _config = config;
        _server = server;
        _tunnel = tunnel;
        _startMinimized = startMinimized;

        Text = "PC Temp Monitor Agent";
        Size = new Size(460, 610);
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Color.FromArgb(11, 14, 20);
        ForeColor = Color.FromArgb(241, 245, 251);
        Font = new Font("Segoe UI", 9.5f, FontStyle.Regular);
        Icon = Icon.ExtractAssociatedIcon(Environment.ProcessPath ?? Application.ExecutablePath) ?? CreateTrayIcon();

        BuildLayout();
        RenderQr();

        _trayIcon = new NotifyIcon
        {
            Icon = Icon,
            Text = "PC Temp Monitor Agent",
            Visible = true,
            ContextMenuStrip = BuildTrayMenu()
        };
        _trayIcon.DoubleClick += (_, _) => RestoreWindow();

        _server.OnSnapshot += snap =>
        {
            if (IsHandleCreated && !IsDisposed)
                BeginInvoke(() => UpdateMetrics(snap));
        };
        _server.OnClientCountChanged += count =>
        {
            if (IsHandleCreated && !IsDisposed)
                BeginInvoke(() => UpdateStatus(count));
        };
        _tunnel.OnStatusChanged += (_, status) =>
        {
            if (IsHandleCreated && !IsDisposed)
                BeginInvoke(() =>
                {
                    _lblRemote.Text = $"Remote: {status}";
                    _btnTunnel.Text = _tunnel.IsRunning ? "Stop Tunnel" : "Start Tunnel";
                    RenderQr();
                });
        };

        UpdateMetrics(_server.Latest);
        UpdateStatus(_server.ClientCount);

        if (_startMinimized)
        {
            WindowState = FormWindowState.Minimized;
            ShowInTaskbar = false;
        }
    }

    private void BuildLayout()
    {
        var header = new Label
        {
            Text = "PC TEMP MONITOR",
            Font = new Font("Segoe UI", 13f, FontStyle.Bold),
            ForeColor = Color.FromArgb(72, 219, 178),
            Location = new Point(22, 16),
            AutoSize = true
        };
        Controls.Add(header);

        _lblStatus.Location = new Point(22, 44);
        _lblStatus.AutoSize = true;
        _lblStatus.ForeColor = Color.FromArgb(160, 175, 195);
        Controls.Add(_lblStatus);

        int cardY = 74;
        Controls.Add(CreateMetricCard("CPU", 22, cardY, _lblCpuVal));
        Controls.Add(CreateMetricCard("GPU", 232, cardY, _lblGpuVal));
        Controls.Add(CreateMetricCard("VRAM / POWER", 22, cardY + 76, _lblVramVal));
        Controls.Add(CreateMetricCard("RAM", 232, cardY + 76, _lblRamVal));

        _lblRemote.Text = $"Remote: {_tunnel.Status}";
        _lblRemote.Location = new Point(22, 232);
        _lblRemote.Size = new Size(288, 22);
        _lblRemote.ForeColor = Color.FromArgb(96, 165, 250);
        Controls.Add(_lblRemote);

        _btnTunnel.Text = _tunnel.IsRunning ? "Stop Tunnel" : "Start Tunnel";
        _btnTunnel.Location = new Point(316, 228);
        _btnTunnel.Size = new Size(108, 28);
        _btnTunnel.FlatStyle = FlatStyle.Flat;
        _btnTunnel.BackColor = Color.FromArgb(42, 48, 64);
        _btnTunnel.ForeColor = Color.FromArgb(230, 236, 245);
        _btnTunnel.Click += (_, _) =>
        {
            if (_tunnel.IsRunning) _tunnel.Stop();
            else _tunnel.StartTunnel(_config.RemoteUrl);
        };
        Controls.Add(_btnTunnel);

        var qrTitle = new Label
        {
            Text = "Scan with Android App (Pairs Remote + LAN)",
            Font = new Font("Segoe UI", 9.5f, FontStyle.Bold),
            ForeColor = Color.FromArgb(220, 228, 240),
            Location = new Point(22, 268),
            AutoSize = true
        };
        Controls.Add(qrTitle);

        _qrBox.Location = new Point(132, 296);
        _qrBox.Size = new Size(180, 180);
        _qrBox.SizeMode = PictureBoxSizeMode.Zoom;
        _qrBox.BackColor = Color.White;
        Controls.Add(_qrBox);

        _lblEndpoint.Location = new Point(18, 484);
        _lblEndpoint.Size = new Size(410, 34);
        _lblEndpoint.TextAlign = ContentAlignment.MiddleCenter;
        _lblEndpoint.ForeColor = Color.FromArgb(150, 170, 195);
        _lblEndpoint.Font = new Font("Consolas", 8f);
        Controls.Add(_lblEndpoint);

        bool updatingAutoStart = false;
        _chkAutoStart.Text = "Auto-start (Elevated)";
        _chkAutoStart.Location = new Point(22, 530);
        _chkAutoStart.AutoSize = true;
        _chkAutoStart.Checked = StartupHelper.IsEnabled();
        _chkAutoStart.CheckedChanged += (_, _) =>
        {
            if (updatingAutoStart) return;
            if (!StartupHelper.SetEnabled(_chkAutoStart.Checked))
            {
                updatingAutoStart = true;
                _chkAutoStart.Checked = StartupHelper.IsEnabled();
                updatingAutoStart = false;
                MessageBox.Show("Failed to update scheduled task.", "PC Temp Agent",
                    MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
        };
        Controls.Add(_chkAutoStart);

        var btnCopy = CreateButton("Copy JSON", 215, 526, 96);
        btnCopy.Click += (_, _) =>
        {
            Clipboard.SetText(_config.BuildPairingPayload(activeRemoteUrl: _tunnel.PublicUrl));
            _trayIcon.ShowBalloonTip(1500, "Copied", "Pairing payload copied to clipboard.", ToolTipIcon.Info);
        };
        Controls.Add(btnCopy);

        var btnRegen = CreateButton("New Token", 320, 526, 102);
        btnRegen.Click += (_, _) =>
        {
            _config.RegenerateToken();
            _server.DisconnectAllClients();
            RenderQr();
        };
        Controls.Add(btnRegen);
    }

    private Panel CreateMetricCard(string title, int x, int y, Label valueLabel)
    {
        var panel = new Panel
        {
            Location = new Point(x, y),
            Size = new Size(194, 68),
            BackColor = Color.FromArgb(19, 24, 35)
        };
        panel.Paint += (_, e) =>
        {
            using var pen = new Pen(Color.FromArgb(34, 43, 59), 1f);
            e.Graphics.DrawRectangle(pen, 0, 0, panel.Width - 1, panel.Height - 1);
            using var accent = new SolidBrush(Color.FromArgb(76, 224, 179));
            e.Graphics.FillRectangle(accent, 0, 0, 3, panel.Height);
        };
        var lblTitle = new Label
        {
            Text = title,
            Font = new Font("Segoe UI", 7.75f, FontStyle.Bold),
            ForeColor = Color.FromArgb(148, 163, 184),
            Location = new Point(14, 9),
            AutoSize = true
        };
        valueLabel.Text = "--";
        valueLabel.Font = new Font("Segoe UI", 12.5f, FontStyle.Bold);
        valueLabel.ForeColor = Color.FromArgb(241, 245, 251);
        valueLabel.Location = new Point(14, 30);
        valueLabel.Size = new Size(170, 28);
        panel.Controls.Add(lblTitle);
        panel.Controls.Add(valueLabel);
        return panel;
    }

    private static Button CreateButton(string text, int x, int y, int width)
    {
        var btn = new Button
        {
            Text = text,
            Location = new Point(x, y),
            Size = new Size(width, 30),
            FlatStyle = FlatStyle.Flat,
            BackColor = Color.FromArgb(28, 35, 50),
            ForeColor = Color.FromArgb(241, 245, 251),
            Cursor = Cursors.Hand
        };
        btn.FlatAppearance.BorderColor = Color.FromArgb(46, 58, 82);
        btn.FlatAppearance.MouseOverBackColor = Color.FromArgb(40, 50, 72);
        return btn;
    }

    private ContextMenuStrip BuildTrayMenu()
    {
        var menu = new ContextMenuStrip();
        menu.Items.Add("Open Monitor", null, (_, _) => RestoreWindow());
        menu.Items.Add("Copy Pairing JSON", null, (_, _) =>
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
        var remoteLine = !string.IsNullOrWhiteSpace(remote) ? remote : "(LAN only — click Start Tunnel)";
        _lblEndpoint.Text = $"{remoteLine}\nLAN: {ip}:{_config.Port} • token: {_config.Token[..8]}…";

        using var generator = new QRCodeGenerator();
        using var data = generator.CreateQrCode(payload, QRCodeGenerator.ECCLevel.M);
        using var qr = new QRCode(data);
        var old = _qrBox.Image;
        _qrBox.Image = qr.GetGraphic(8);
        old?.Dispose();
    }

    private void UpdateMetrics(TelemetrySnapshot s)
    {
        _lblCpuVal.Text = $"{Fmt(s.CpuTemp, "°C")}  ({Fmt(s.CpuUsage, "%")})";
        _lblCpuVal.ForeColor = ThermalColor(s.CpuTemp);
        _lblGpuVal.Text = $"{Fmt(s.GpuTemp, "°C")}  ({Fmt(s.GpuUsage, "%")})";
        _lblGpuVal.ForeColor = ThermalColor(s.GpuTemp);
        var vram = s.VramUsedMb.HasValue ? $"{s.VramUsedMb:0} MB" : "--";
        var pwr = s.GpuPowerW.HasValue ? $"{s.GpuPowerW:0}W" : "--";
        _lblVramVal.Text = $"{vram} • {pwr}";
        _lblRamVal.Text = s.RamUsagePercent.HasValue
            ? $"{s.RamUsagePercent:0}%  ({Fmt(s.RamUsedGb, "G")})"
            : "--";

        var tip = $"CPU {Fmt(s.CpuTemp, "°C")} | GPU {Fmt(s.GpuTemp, "°C")}";
        _trayIcon.Text = tip.Length > 63 ? tip[..63] : tip;
    }

    private void UpdateStatus(int clients)
    {
        _lblStatus.Text = $"Server active • {clients} client(s) connected";
    }

    private static string Fmt(double? v, string unit) => v.HasValue ? $"{v.Value:0.#}{unit}" : "N/A";

    private static Color ThermalColor(double? tempC) => tempC switch
    {
        >= 80 => Color.FromArgb(255, 92, 92),
        >= 65 => Color.FromArgb(255, 180, 67),
        > 0 => Color.FromArgb(76, 224, 179),
        _ => Color.FromArgb(241, 245, 251)
    };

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
            Hide();
            ShowInTaskbar = false;
            return;
        }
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
            using var bg = new SolidBrush(Color.FromArgb(24, 30, 42));
            g.FillEllipse(bg, 1, 1, 30, 30);
            using var pen = new Pen(Color.FromArgb(72, 219, 178), 3f);
            g.DrawArc(pen, 5, 5, 22, 22, 135, 270);
            using var dot = new SolidBrush(Color.FromArgb(72, 219, 178));
            g.FillEllipse(dot, 13, 13, 6, 6);
        }
        return Icon.FromHandle(bmp.GetHicon());
    }
}
