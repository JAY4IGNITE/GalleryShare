# Run this in an Administrator PowerShell if your Android phone cannot discover or reach the laptop.
param(
    [int]$HttpPort = 8765,
    [int]$TcpPort = 8766,
    [int]$MdnsPort = 5353
)

function Ensure-FirewallRule {
    param(
        [string]$DisplayName,
        [string]$Protocol,
        [int]$LocalPort
    )

    $Existing = Get-NetFirewallRule -DisplayName $DisplayName -ErrorAction SilentlyContinue
    if ($Existing) {
        Write-Host "Firewall rule '$DisplayName' already exists."
    } else {
        New-NetFirewallRule `
            -DisplayName $DisplayName `
            -Direction Inbound `
            -Protocol $Protocol `
            -LocalPort $LocalPort `
            -Profile Private `
            -Action Allow | Out-Null
        Write-Host "Added Private-network inbound firewall rule for $Protocol port $LocalPort."
    }
}

Ensure-FirewallRule -DisplayName "GallerySync HTTP/Web ($HttpPort)" -Protocol "TCP" -LocalPort $HttpPort
Ensure-FirewallRule -DisplayName "GallerySync Binary Transfer ($TcpPort)" -Protocol "TCP" -LocalPort $TcpPort
Ensure-FirewallRule -DisplayName "GallerySync mDNS Discovery ($MdnsPort)" -Protocol "UDP" -LocalPort $MdnsPort
