using System.Text.Json.Serialization;

namespace PcTempAgent;

public sealed class TelemetrySnapshot
{
    [JsonPropertyName("cpu_temp")]
    public double? CpuTemp { get; set; }

    [JsonPropertyName("cpu_usage")]
    public double? CpuUsage { get; set; }

    [JsonPropertyName("gpu_temp")]
    public double? GpuTemp { get; set; }

    [JsonPropertyName("gpu_hotspot")]
    public double? GpuHotspot { get; set; }

    [JsonPropertyName("gpu_usage")]
    public double? GpuUsage { get; set; }

    [JsonPropertyName("vram_used_mb")]
    public double? VramUsedMb { get; set; }

    [JsonPropertyName("vram_total_mb")]
    public double? VramTotalMb { get; set; }

    [JsonPropertyName("gpu_power_w")]
    public double? GpuPowerW { get; set; }

    [JsonPropertyName("cpu_fan_rpm")]
    public int? CpuFanRpm { get; set; }

    [JsonPropertyName("gpu_fan_rpm")]
    public int? GpuFanRpm { get; set; }

    [JsonPropertyName("case_fan_rpm")]
    public int? CaseFanRpm { get; set; }

    [JsonPropertyName("ram_usage_percent")]
    public double? RamUsagePercent { get; set; }

    [JsonPropertyName("ram_used_gb")]
    public double? RamUsedGb { get; set; }

    [JsonPropertyName("ram_total_gb")]
    public double? RamTotalGb { get; set; }

    [JsonPropertyName("cpu_name")]
    public string? CpuName { get; set; }

    [JsonPropertyName("gpu_name")]
    public string? GpuName { get; set; }

    [JsonPropertyName("hostname")]
    public string Hostname { get; set; } = Environment.MachineName;

    [JsonPropertyName("timestamp")]
    public string Timestamp { get; set; } = DateTimeOffset.UtcNow.ToString("o");
}
