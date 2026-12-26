using LibreHardwareMonitor.Hardware;

namespace PcTempAgent;

public sealed class HardwareMonitorService : IDisposable
{
    private readonly Computer _computer;
    private readonly object _lock = new();
    private bool _disposed;

    public HardwareMonitorService()
    {
        _computer = new Computer
        {
            IsCpuEnabled = true,
            IsGpuEnabled = true,
            IsMemoryEnabled = true,
            IsMotherboardEnabled = true,
            IsControllerEnabled = false,
            IsNetworkEnabled = false,
            IsStorageEnabled = false
        };
        _computer.Open();
    }

    private sealed class UpdateVisitor : IVisitor
    {
        public void VisitComputer(IComputer computer) => computer.Traverse(this);
        public void VisitHardware(IHardware hardware)
        {
            hardware.Update();
            foreach (var sub in hardware.SubHardware)
            {
                sub.Accept(this);
            }
        }
        public void VisitSensor(ISensor sensor) { }
        public void VisitParameter(IParameter parameter) { }
    }

    private readonly UpdateVisitor _visitor = new();

    public TelemetrySnapshot Read()
    {
        lock (_lock)
        {
            if (_disposed) return new TelemetrySnapshot();

            try
            {
                _computer.Accept(_visitor);
            }
            catch
            {
                // Keep returning whatever sensors are available
            }

            var snapshot = new TelemetrySnapshot
            {
                Hostname = Environment.MachineName,
                Timestamp = DateTimeOffset.UtcNow.ToString("o")
            };

            ReadCpu(snapshot);
            ReadGpu(snapshot);
            ReadMemory(snapshot);
            ReadFans(snapshot);

            return snapshot;
        }
    }

    private void ReadCpu(TelemetrySnapshot s)
    {
        var cpu = _computer.Hardware.FirstOrDefault(h => h.HardwareType == HardwareType.Cpu);
        if (cpu == null) return;

        s.CpuName = cpu.Name;

        // CPU Temperature priority: Tctl/Tdie -> Package -> Core Max -> Core Average -> any non-distance temp
        var temps = cpu.Sensors.Where(x => x.SensorType == SensorType.Temperature && x.Value.HasValue).ToList();
        var cpuTemp = FindSensorByName(temps,
            "core (tctl/tdie)",
            "tctl/tdie",
            "cpu package",
            "package",
            "core max",
            "ccd1 (tdie)",
            "core average",
            "cpu die");

        if (cpuTemp == null)
        {
            cpuTemp = temps.FirstOrDefault(x =>
                !x.Name.Contains("distance", StringComparison.OrdinalIgnoreCase) &&
                !x.Name.Contains("max", StringComparison.OrdinalIgnoreCase));
        }

        // Fallback to motherboard CPU temp if CPU hardware exposes none
        if (cpuTemp == null)
        {
            var mb = _computer.Hardware.FirstOrDefault(h => h.HardwareType == HardwareType.Motherboard);
            if (mb != null)
            {
                var mbTemps = mb.SubHardware.SelectMany(sh => sh.Sensors)
                    .Concat(mb.Sensors)
                    .Where(x => x.SensorType == SensorType.Temperature && x.Value.HasValue)
                    .ToList();
                cpuTemp = FindSensorByName(mbTemps, "cpu", "cpu package", "tmpin0");
            }
        }

        s.CpuTemp = RoundPositive(cpuTemp?.Value);

        var loads = cpu.Sensors.Where(x => x.SensorType == SensorType.Load && x.Value.HasValue).ToList();
        var totalLoad = FindSensorByName(loads, "cpu total", "total");
        s.CpuUsage = RoundClampPercent(totalLoad?.Value);
    }

    private void ReadGpu(TelemetrySnapshot s)
    {
        // Prefer discrete NVIDIA/AMD GPU over integrated Intel/AMD
        var gpus = _computer.Hardware
            .Where(h => h.HardwareType is HardwareType.GpuNvidia or HardwareType.GpuAmd or HardwareType.GpuIntel)
            .OrderByDescending(h => h.HardwareType == HardwareType.GpuNvidia ? 3 :
                                    h.HardwareType == HardwareType.GpuAmd ? 2 : 1)
            .ToList();

        var gpu = gpus.FirstOrDefault(g => g.Sensors.Any(x => x.Value.HasValue)) ?? gpus.FirstOrDefault();
        if (gpu == null) return;

        s.GpuName = gpu.Name;

        var sensors = gpu.Sensors.Where(x => x.Value.HasValue).ToList();

        var temps = sensors.Where(x => x.SensorType == SensorType.Temperature).ToList();
        var coreTemp = FindSensorByName(temps, "gpu core", "core", "gpu temperature");
        var hotspotTemp = FindSensorByName(temps, "gpu hot spot", "hot spot", "hotspot", "gpu hotspot");

        s.GpuTemp = RoundPositive(coreTemp?.Value);
        s.GpuHotspot = RoundPositive(hotspotTemp?.Value);

        var loads = sensors.Where(x => x.SensorType == SensorType.Load).ToList();
        var coreLoad = FindSensorByName(loads, "gpu core", "d3d 3d", "core");
        s.GpuUsage = RoundClampPercent(coreLoad?.Value);

        var smallData = sensors.Where(x => x.SensorType == SensorType.SmallData).ToList();
        var vramUsed = FindSensorByName(smallData, "gpu memory used", "d3d dedicated memory used", "memory used");
        var vramTotal = FindSensorByName(smallData, "gpu memory total", "memory total");

        s.VramUsedMb = RoundNonNegative(vramUsed?.Value);
        s.VramTotalMb = RoundPositive(vramTotal?.Value);

        var powers = sensors.Where(x => x.SensorType == SensorType.Power).ToList();
        var power = FindSensorByName(powers, "gpu package", "gpu power", "total board power", "power");
        s.GpuPowerW = RoundNonNegative(power?.Value);

        // Read fan RPM from the SAME selected GPU (never mix GPUs)
        var gFan = sensors.FirstOrDefault(x => x.SensorType == SensorType.Fan && x.Value.HasValue && x.Value > 0);
        if (gFan?.Value is float gv && float.IsFinite(gv)) s.GpuFanRpm = (int)Math.Round(gv);
    }

    private void ReadMemory(TelemetrySnapshot s)
    {
        var mem = _computer.Hardware.FirstOrDefault(h => h.HardwareType == HardwareType.Memory && !h.Name.Contains("Virtual", StringComparison.OrdinalIgnoreCase))
                  ?? _computer.Hardware.FirstOrDefault(h => h.HardwareType == HardwareType.Memory);
        if (mem == null) return;

        var loads = mem.Sensors.Where(x => x.SensorType == SensorType.Load && x.Value.HasValue).ToList();
        var memLoad = FindSensorByName(loads, "memory");
        s.RamUsagePercent = RoundClampPercent(memLoad?.Value);

        var data = mem.Sensors.Where(x => x.SensorType == SensorType.Data && x.Value.HasValue).ToList();
        var used = FindSensorByName(data, "memory used");
        var avail = FindSensorByName(data, "memory available");

        if (used?.Value is float u && u >= 0)
        {
            s.RamUsedGb = Math.Round((double)u, 1);
            if (avail?.Value is float a && a >= 0)
            {
                s.RamTotalGb = Math.Round((double)(u + a), 1);
            }
        }
    }

    private void ReadFans(TelemetrySnapshot s)
    {
        // Motherboard SuperIO CPU & Case fans (explicit CPU-name match before generic Fan #1 fallback)
        var mb = _computer.Hardware.FirstOrDefault(h => h.HardwareType == HardwareType.Motherboard);
        if (mb != null)
        {
            var fans = mb.SubHardware.SelectMany(sh => sh.Sensors)
                .Concat(mb.Sensors)
                .Where(x => x.SensorType == SensorType.Fan && x.Value.HasValue && x.Value > 0)
                .ToList();

            var cpuFan = FindSensorByName(fans, "cpu fan", "cpu")
                         ?? FindSensorByName(fans, "fan #1", "fan 1");
            if (cpuFan?.Value is float cv && float.IsFinite(cv)) s.CpuFanRpm = (int)Math.Round(cv);

            var caseFan = fans.FirstOrDefault(f => f != cpuFan);
            if (caseFan?.Value is float cfv && float.IsFinite(cfv)) s.CaseFanRpm = (int)Math.Round(cfv);
        }
    }

    private static ISensor? FindSensorByName(List<ISensor> sensors, params string[] preferredNames)
    {
        foreach (var target in preferredNames)
        {
            var exact = sensors.FirstOrDefault(x => x.Name.Equals(target, StringComparison.OrdinalIgnoreCase));
            if (exact != null) return exact;
        }
        foreach (var target in preferredNames)
        {
            var partial = sensors.FirstOrDefault(x => x.Name.Contains(target, StringComparison.OrdinalIgnoreCase));
            if (partial != null) return partial;
        }
        return null;
    }

    private static double? RoundPositive(float? v) =>
        v.HasValue && float.IsFinite(v.Value) && v.Value > 0 ? Math.Round((double)v.Value, 1) : null;

    private static double? RoundNonNegative(float? v) =>
        v.HasValue && float.IsFinite(v.Value) && v.Value >= 0 ? Math.Round((double)v.Value, 1) : null;

    private static double? RoundClampPercent(float? v) =>
        v.HasValue && float.IsFinite(v.Value) && v.Value >= 0 ? Math.Round(Math.Clamp((double)v.Value, 0, 100), 1) : null;

    public void Dispose()
    {
        lock (_lock)
        {
            if (_disposed) return;
            _disposed = true;
            try { _computer.Close(); } catch { }
        }
    }
}
