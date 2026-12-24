param(
    [ValidateSet("patch", "minor", "major")]
    [string]$Part = "patch"
)
$propsPath = Join-Path $PSScriptRoot "..\version.properties"
$lines = Get-Content $propsPath
$code = 1
$name = "1.0.0"
foreach ($l in $lines) {
    if ($l -match "^VERSION_CODE=(\d+)") { $code = [int]$matches[1] }
    if ($l -match "^VERSION_NAME=(\d+)\.(\d+)\.(\d+)") {
        $maj = [int]$matches[1]; $min = [int]$matches[2]; $pat = [int]$matches[3]
        switch ($Part) {
            "major" { $maj++; $min = 0; $pat = 0 }
            "minor" { $min++; $pat = 0 }
            "patch" { $pat++ }
        }
        $name = "$maj.$min.$pat"
    }
}
$code++
Set-Content -Path $propsPath -Value "VERSION_CODE=$code`nVERSION_NAME=$name"
Write-Host "Bumped version -> $name (code $code)"
