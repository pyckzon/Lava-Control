<#
.SYNOPSIS
    Verifica que LavaControl escuche solo en 127.0.0.1:$Port.
.DESCRIPTION
    No arranca la aplicación: valida un proceso ya en ejecución. Falla si el
    listener no está en loopback o si la app responde desde la IP de LAN.
.PARAMETER Port
    Puerto HTTP a verificar.
.EXAMPLE
    .\scripts\verify-loopback.ps1 -Port 8080
#>
param (
    [int] $Port = 8080
)

$ErrorActionPreference = "Stop"

Write-Host "=== Verificación de loopback para puerto $Port ==="

$listeners = @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
if ($listeners.Count -eq 0) {
    Write-Error "No hay listener en el puerto $Port. ¿Está corriendo LavaControl?"
    exit 1
}

$addresses = @($listeners | Select-Object -ExpandProperty LocalAddress -Unique)
Write-Host ("Direcciones en escucha: " + ($addresses -join ", "))

$badAddresses = @($addresses | Where-Object { $_ -ne "127.0.0.1" })
if ($badAddresses.Count -gt 0) {
    Write-Error ("El listener está en " + ($badAddresses -join ", ") + "; se espera solo 127.0.0.1. La app está expuesta.")
    exit 1
}

Write-Host "OK: solo escucha en 127.0.0.1:$Port"

$lanIp = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -ne "0.0.0.0" } |
    Select-Object -First 1 -ExpandProperty IPAddress

if (-not $lanIp) {
    Write-Host "No se detectó IP de LAN; no hay prueba externa que hacer."
    exit 0
}

Write-Host "Probando conexión desde la IP de LAN $lanIp (debe fallar)..."
$client = New-Object System.Net.Sockets.TcpClient
try {
    $task = $client.ConnectAsync($lanIp, $Port)
    if ($task.Wait(3000) -and $client.Connected) {
        Write-Error "ALARMA: la app respondió en $lanIp`:$Port. Está expuesta a la LAN."
        exit 1
    }
    Write-Host "OK: la conexión desde LAN no se estableció."
}
catch {
    Write-Host "OK: la conexión desde LAN fue rechazada."
}
finally {
    $client.Close()
}

exit 0
