using System.Diagnostics;
using System.Security;
using System.Text;

namespace PcTempAgent;

public static class StartupHelper
{
    private const string TaskName = "PcTempAgent";

    public static bool IsEnabled()
    {
        try
        {
            var psi = new ProcessStartInfo("schtasks.exe", $"/Query /TN \"{TaskName}\"")
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true
            };
            using var p = Process.Start(psi);
            p?.WaitForExit(4000);
            return p?.ExitCode == 0;
        }
        catch
        {
            return false;
        }
    }

    public static bool SetEnabled(bool enabled)
    {
        try
        {
            if (!enabled)
            {
                var del = new ProcessStartInfo("schtasks.exe", $"/Delete /F /TN \"{TaskName}\"")
                {
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true
                };
                using var p = Process.Start(del);
                p?.WaitForExit(5000);
                return p?.ExitCode == 0;
            }

            string exePath = SecurityElement.Escape(Environment.ProcessPath ?? Application.ExecutablePath) ?? "";
            string xml = $"""
                <?xml version="1.0" encoding="UTF-16"?>
                <Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
                  <Triggers>
                    <LogonTrigger>
                      <Enabled>true</Enabled>
                    </LogonTrigger>
                  </Triggers>
                  <Principals>
                    <Principal id="Author">
                      <LogonType>InteractiveToken</LogonType>
                      <RunLevel>HighestAvailable</RunLevel>
                    </Principal>
                  </Principals>
                  <Settings>
                    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>
                    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>
                    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>
                    <ExecutionTimeLimit>PT0S</ExecutionTimeLimit>
                    <StartWhenAvailable>true</StartWhenAvailable>
                    <Enabled>true</Enabled>
                  </Settings>
                  <Actions Context="Author">
                    <Exec>
                      <Command>{exePath}</Command>
                      <Arguments>--minimized</Arguments>
                    </Exec>
                  </Actions>
                </Task>
                """;

            var xmlPath = Path.Combine(Path.GetTempPath(), "pctempagent_task.xml");
            File.WriteAllText(xmlPath, xml, Encoding.Unicode);
            try
            {
                var psi = new ProcessStartInfo("schtasks.exe", $"/Create /F /TN \"{TaskName}\" /XML \"{xmlPath}\"")
                {
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true
                };
                using var p = Process.Start(psi);
                p?.WaitForExit(5000);
                return p?.ExitCode == 0;
            }
            finally
            {
                try { File.Delete(xmlPath); } catch { }
            }
        }
        catch
        {
            return false;
        }
    }
}
