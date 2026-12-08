<#
.SYNOPSIS
    Genera la app-image offline de LavaControl con jpackage.
.DESCRIPTION
    No descarga nada. Requiere JDK 25 (JAVA_HOME) y el jar ya construido con
    `.\gradlew.bat bootJar`. jpackage crea su propio runtime recortado con
    --jlink-options; no se genera un runtime aparte.
.PARAMETER Jar
    Ruta del jar de Spring Boot.
.PARAMETER Version
    Versión de la aplicación para jpackage.
.PARAMETER OutputDir
    Carpeta destino de la app-image.
.EXAMPLE
    .\packaging\build-app-image.ps1 -Version 0.1.0 -OutputDir .\dist
#>
param (
    [string] $Jar = "build/libs/lava-control-0.1.0-SNAPSHOT.jar",
    [string] $Version = "0.1.0",
    [string] $OutputDir = "."
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $Jar)) {
    Write-Error "No se encuentra el jar: $Jar. Ejecuta primero .\gradlew.bat bootJar."
    exit 1
}

if (-not $env:JAVA_HOME) {
    Write-Error "JAVA_HOME no está definido. Se requiere JDK 25."
    exit 1
}

$jpackage = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
if (-not (Test-Path $jpackage)) {
    Write-Error "No se encontró jpackage en $jpackage. Verifica JAVA_HOME."
    exit 1
}

$jarPath    = (Resolve-Path $Jar).Path
$jarDir     = Split-Path $jarPath -Parent
$inputDir   = Join-Path $jarDir "jpackage-input"
$outputDir  = [System.IO.Path]::GetFullPath($OutputDir)

if (-not (Test-Path $outputDir)) {
    New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
}

if (Test-Path $inputDir) {
    Remove-Item -Path $inputDir -Recurse -Force
}
New-Item -ItemType Directory -Path $inputDir -Force | Out-Null
Copy-Item -Path $jarPath -Destination (Join-Path $inputDir "lava-control.jar")

$jpackageArgs = @(
    "--type", "app-image",
    "--name", "LavaControl",
    "--app-version", $Version,
    "--input", $inputDir,
    "--main-jar", "lava-control.jar",
    "--main-class", "com.lavacontrol.LavaControlApplication",
    "--java-options", "-Xmx384m -XX:MaxMetaspaceSize=160m -Dfile.encoding=UTF-8",
    "--jlink-options", "--strip-debug --no-header-files --no-man-pages --bind-services",
    "--dest", $outputDir
)

Write-Host "Generando app-image con jpackage..."
& $jpackage @jpackageArgs
if ($LASTEXITCODE -ne 0) {
    Write-Error "jpackage falló con código $LASTEXITCODE."
    exit $LASTEXITCODE
}

Write-Host "=== App-image generada en $outputDir\LavaControl ==="
Write-Host "Siguiente paso: instalar el servicio WinSW (ver packaging\README.md)."
