# Run this in an Administrator PowerShell if your Android phone cannot reach the laptop URL.
param(
    [int]$Port = 8765
)

$RuleName = "Mobile Gallery Sync (Port $Port)"
$Existing = Get-NetFirewallRule -DisplayName $RuleName -ErrorAction SilentlyContinue
if ($Existing) {
    Write-Host "Firewall rule '$RuleName' already exists."
} else {
    New-NetFirewallRule `
        -DisplayName $RuleName `
        -Direction Inbound `
        -Protocol TCP `
        -LocalPort $Port `
        -Profile Private `
        -Action Allow | Out-Null
    Write-Host "Added Private-network inbound firewall rule for TCP port $Port."
}
