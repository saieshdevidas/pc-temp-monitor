using System.Collections.Concurrent;
using System.Net;
using System.Net.WebSockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace PcTempAgent;

public sealed class TelemetryServer : IDisposable
{
    private const int MaxClients = 16;
    private const int MaxAuthFailuresPerWindow = 10;
    private const int MaxAuthFailureEntries = 1024;
    private static readonly TimeSpan AuthWindow = TimeSpan.FromMinutes(1);

    private readonly PairingConfig _config;
    private readonly HardwareMonitorService _monitor;
    private readonly HttpListener _listener = new();
    private readonly ConcurrentDictionary<Guid, WebSocket> _clients = new();
    private readonly ConcurrentDictionary<string, (int Count, DateTimeOffset WindowStart)> _authFailures = new();
    private readonly CancellationTokenSource _cts = new();
    private int _activeSlots;

    private Task? _acceptTask;
    private Task? _broadcastTask;
    private volatile TelemetrySnapshot _latest = new();

    public event Action<TelemetrySnapshot>? OnSnapshot;
    public event Action<int>? OnClientCountChanged;

    public TelemetrySnapshot Latest => _latest;
    public int ClientCount => _clients.Count;
    public string BoundPrefix { get; private set; } = "";
    public Func<string?>? ActiveRemoteUrlProvider { get; set; }

    public TelemetryServer(PairingConfig config, HardwareMonitorService monitor)
    {
        _config = config;
        _monitor = monitor;
    }

    public void Start()
    {
        try
        {
            var prefix = $"http://+:{_config.Port}/";
            _listener.Prefixes.Add(prefix);
            _listener.Start();
            BoundPrefix = prefix;
        }
        catch
        {
            _listener.Prefixes.Clear();
            var fallback = $"http://127.0.0.1:{_config.Port}/";
            _listener.Prefixes.Add(fallback);
            _listener.Start();
            BoundPrefix = fallback;
        }

        _latest = _monitor.Read();
        OnSnapshot?.Invoke(_latest);

        _acceptTask = Task.Run(() => AcceptLoopAsync(_cts.Token));
        _broadcastTask = Task.Run(() => BroadcastLoopAsync(_cts.Token));
    }

    private async Task AcceptLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && _listener.IsListening)
        {
            HttpListenerContext ctx;
            try
            {
                ctx = await _listener.GetContextAsync().ConfigureAwait(false);
            }
            catch
            {
                break;
            }

            _ = Task.Run(() => HandleContextAsync(ctx, ct), ct);
        }
    }

    private async Task HandleContextAsync(HttpListenerContext ctx, CancellationToken ct)
    {
        try
        {
            AddSecurityHeaders(ctx.Response);

            var path = ctx.Request.Url?.AbsolutePath ?? "/";
            var clientKey = GetClientKey(ctx.Request);

            if (path.Equals("/health", StringComparison.OrdinalIgnoreCase))
            {
                await WriteJsonAsync(ctx.Response, 200, new { status = "ok", version = "1.1.0", port = _config.Port });
                return;
            }

            // Strictly local-only: block both non-loopback IPs AND requests proxied through cloudflared/reverse proxies
            if (path.Equals("/api/qr", StringComparison.OrdinalIgnoreCase))
            {
                var remoteIp = ctx.Request.RemoteEndPoint?.Address;
                bool isProxied = !string.IsNullOrEmpty(ctx.Request.Headers["CF-Connecting-IP"]) ||
                                 !string.IsNullOrEmpty(ctx.Request.Headers["X-Forwarded-For"]) ||
                                 !string.IsNullOrEmpty(ctx.Request.Headers["True-Client-IP"]);
                if (remoteIp == null || !IPAddress.IsLoopback(remoteIp) || isProxied)
                {
                    await WriteJsonAsync(ctx.Response, 403, new { error = "localhost_only" });
                    return;
                }
                await WriteJsonAsync(ctx.Response, 200, JsonDocument.Parse(
                    _config.BuildPairingPayload(activeRemoteUrl: ActiveRemoteUrlProvider?.Invoke())).RootElement);
                return;
            }

            if (IsRateLimited(clientKey))
            {
                await WriteJsonAsync(ctx.Response, 429, new { error = "rate_limited" });
                return;
            }

            var providedToken = ExtractToken(ctx.Request);

            if (path.Equals("/api/metrics", StringComparison.OrdinalIgnoreCase))
            {
                if (!IsValidToken(providedToken))
                {
                    RecordAuthFailure(clientKey);
                    await WriteJsonAsync(ctx.Response, 401, new { error = "invalid_token" });
                    return;
                }
                await WriteJsonAsync(ctx.Response, 200, _latest);
                return;
            }

            if (path.Equals("/ws", StringComparison.OrdinalIgnoreCase))
            {
                if (!IsValidToken(providedToken))
                {
                    RecordAuthFailure(clientKey);
                    await WriteJsonAsync(ctx.Response, 401, new { error = "invalid_token" });
                    return;
                }

                if (!ctx.Request.IsWebSocketRequest)
                {
                    await WriteJsonAsync(ctx.Response, 400, new { error = "websocket_required" });
                    return;
                }

                if (Interlocked.Increment(ref _activeSlots) > MaxClients)
                {
                    Interlocked.Decrement(ref _activeSlots);
                    await WriteJsonAsync(ctx.Response, 503, new { error = "too_many_clients" });
                    return;
                }

                WebSocket? ws = null;
                var id = Guid.NewGuid();
                try
                {
                    var wsCtx = await ctx.AcceptWebSocketAsync(subProtocol: null).ConfigureAwait(false);
                    ws = wsCtx.WebSocket;
                    _clients[id] = ws;
                    OnClientCountChanged?.Invoke(_clients.Count);

                    var initial = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(_latest));
                    await ws.SendAsync(initial, WebSocketMessageType.Text, true, ct).ConfigureAwait(false);

                    var buf = new byte[4096];
                    int messageBytes = 0;
                    while (ws.State == WebSocketState.Open && !ct.IsCancellationRequested)
                    {
                        var res = await ws.ReceiveAsync(buf, ct).ConfigureAwait(false);
                        if (res.MessageType == WebSocketMessageType.Close)
                        {
                            await ws.CloseAsync(WebSocketCloseStatus.NormalClosure, "bye", ct).ConfigureAwait(false);
                            break;
                        }
                        messageBytes += res.Count;
                        if (messageBytes > 4096)
                        {
                            await ws.CloseAsync(WebSocketCloseStatus.MessageTooBig, "max 4KB", ct).ConfigureAwait(false);
                            break;
                        }
                        if (res.EndOfMessage)
                        {
                            messageBytes = 0;
                        }
                    }
                }
                catch
                {
                    // Client disconnected
                }
                finally
                {
                    _clients.TryRemove(id, out _);
                    try { ws?.Dispose(); } catch { }
                    Interlocked.Decrement(ref _activeSlots);
                    OnClientCountChanged?.Invoke(_clients.Count);
                }
                return;
            }

            await WriteJsonAsync(ctx.Response, 404, new { error = "not_found" });
        }
        catch
        {
            try { ctx.Response.Abort(); } catch { }
        }
    }

    private async Task BroadcastLoopAsync(CancellationToken ct)
    {
        using var timer = new PeriodicTimer(TimeSpan.FromSeconds(2));
        while (await timer.WaitForNextTickAsync(ct).ConfigureAwait(false))
        {
            var snap = _monitor.Read();
            _latest = snap;
            OnSnapshot?.Invoke(snap);

            if (_clients.IsEmpty) continue;

            var payload = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(snap));
            var sendTasks = _clients.Select(kvp => SendWithTimeoutAsync(kvp.Key, kvp.Value, payload, ct));
            await Task.WhenAll(sendTasks).ConfigureAwait(false);
        }
    }

    private async Task SendWithTimeoutAsync(Guid id, WebSocket ws, byte[] payload, CancellationToken ct)
    {
        if (ws.State != WebSocketState.Open)
        {
            _clients.TryRemove(id, out _);
            try { ws.Dispose(); } catch { }
            OnClientCountChanged?.Invoke(_clients.Count);
            return;
        }

        using var sendCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        sendCts.CancelAfter(TimeSpan.FromSeconds(4));
        try
        {
            await ws.SendAsync(payload, WebSocketMessageType.Text, true, sendCts.Token).ConfigureAwait(false);
        }
        catch
        {
            _clients.TryRemove(id, out _);
            try { ws.Abort(); ws.Dispose(); } catch { }
            OnClientCountChanged?.Invoke(_clients.Count);
        }
    }

    public void DisconnectAllClients()
    {
        foreach (var (id, ws) in _clients)
        {
            _clients.TryRemove(id, out _);
            try { ws.Abort(); ws.Dispose(); } catch { }
        }
        OnClientCountChanged?.Invoke(0);
    }

    private static string? ExtractToken(HttpListenerRequest req)
    {
        var auth = req.Headers["Authorization"];
        if (!string.IsNullOrEmpty(auth) && auth.StartsWith("Bearer ", StringComparison.OrdinalIgnoreCase))
        {
            return auth["Bearer ".Length..].Trim();
        }
        return req.QueryString["token"];
    }

    private static string GetClientKey(HttpListenerRequest req)
    {
        var remoteAddr = req.RemoteEndPoint?.Address;
        // Trust forwarding headers ONLY from local loopback proxy (cloudflared)
        if (remoteAddr != null && IPAddress.IsLoopback(remoteAddr))
        {
            var cfIp = req.Headers["CF-Connecting-IP"];
            if (!string.IsNullOrWhiteSpace(cfIp) && IPAddress.TryParse(cfIp.Trim(), out var parsedCf))
                return parsedCf.ToString();
            var xff = req.Headers["X-Forwarded-For"];
            if (!string.IsNullOrWhiteSpace(xff) && IPAddress.TryParse(xff.Split(',')[0].Trim(), out var parsedXff))
                return parsedXff.ToString();
        }
        return remoteAddr?.ToString() ?? "unknown";
    }

    private bool IsRateLimited(string clientKey)
    {
        if (!_authFailures.TryGetValue(clientKey, out var entry)) return false;
        if (DateTimeOffset.UtcNow - entry.WindowStart > AuthWindow)
        {
            _authFailures.TryRemove(clientKey, out _);
            return false;
        }
        return entry.Count >= MaxAuthFailuresPerWindow;
    }

    private void RecordAuthFailure(string clientKey)
    {
        var now = DateTimeOffset.UtcNow;
        if (_authFailures.Count >= MaxAuthFailureEntries)
        {
            foreach (var kvp in _authFailures)
            {
                if (now - kvp.Value.WindowStart > AuthWindow)
                    _authFailures.TryRemove(kvp.Key, out _);
            }
            if (_authFailures.Count >= MaxAuthFailureEntries)
                return;
        }
        _authFailures.AddOrUpdate(
            clientKey,
            _ => (1, now),
            (_, existing) => now - existing.WindowStart > AuthWindow
                ? (1, now)
                : (existing.Count + 1, existing.WindowStart));
    }

    private bool IsValidToken(string? provided)
    {
        if (string.IsNullOrEmpty(provided)) return false;
        var a = Encoding.UTF8.GetBytes(provided);
        var b = Encoding.UTF8.GetBytes(_config.Token);
        return a.Length == b.Length && CryptographicOperations.FixedTimeEquals(a, b);
    }

    private static void AddSecurityHeaders(HttpListenerResponse resp)
    {
        resp.Headers["X-Content-Type-Options"] = "nosniff";
        resp.Headers["Referrer-Policy"] = "no-referrer";
        resp.Headers["Cache-Control"] = "no-store";
    }

    private static async Task WriteJsonAsync(HttpListenerResponse resp, int status, object body)
    {
        resp.StatusCode = status;
        resp.ContentType = "application/json";
        var bytes = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(body));
        resp.ContentLength64 = bytes.Length;
        await resp.OutputStream.WriteAsync(bytes).ConfigureAwait(false);
        resp.Close();
    }

    public void Dispose()
    {
        _cts.Cancel();
        DisconnectAllClients();
        try { _listener.Stop(); _listener.Close(); } catch { }
        _cts.Dispose();
    }
}
