<#
.SYNOPSIS
    Genera la app-image offline de LavaControl con jpackage.
.DESCRIPTION
    No descarga nada. Requiere JDK 25 (JAVA_HOME) y el jar ya construido con
    `.\gradlew.bat bootJar`. jpackage crea su propio runtime recortado con
    --jlink-options; no se genera un runtime aparte.

    Si existe `packaging\winsw\winsw.exe` (o se pasa -WinSW), lo copia como
    `LavaControlService.exe` junto con `LavaControlService.xml` y crea las
    carpetas `logs\`, `tickets\` y `tmp\`: la carpeta resultante es
    directamente instalable en la PC destino, sin internet.

    El artefacto se genera dentro de `build\` (ignorado por git); nunca se
    commitean binarios.
.PARAMETER Jar
    Ruta del jar de Spring Boot.
.PARAMETER Version
    Versión de la aplicación para jpackage (numérica, tipo 0.1.0).
.PARAMETER OutputDir
    Carpeta destino de la app-image. Por defecto `build\app-image`.
.PARAMETER WinSW
    Ruta del ejecutable de WinSW 2.14.2. Por defecto
    `packaging\winsw\winsw.exe`. Si no existe, la imagen se genera igual y se
    avisa del paso manual (ver packaging\README.md).
.EXAMPLE
    .\packaging\build-app-image.ps1 -Version 0.1.0
#>
param (
    [string] $Jar = "build/libs/lava-control-0.1.0-SNAPSHOT.jar",
    [string] $Version = "0.1.0",
    [string] $OutputDir = "build/app-image",
    [string] $WinSW = ""
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $Jar)) {
    Write-Error "No se encuentra el jar: $Jar. Ejecuta primero .\gradlew.bat bootJar."
    exit 1
}

if (-not $env:JAVA_HOME) {
    Write-Error "JAVA_HOME no está definido. Se requiere un JDK 25 con jpackage."
    exit 1
}

$jpackage = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
if (-not (Test-Path $jpackage)) {
    Write-Error "No se encontró jpackage en $jpackage. Verifica JAVA_HOME (debe ser JDK 25)."
    exit 1
}

$javaExe = Join-Path $env:JAVA_HOME "bin\java.exe"
# `java -version` escribe en stderr: se cambia la preferencia sólo para capturarla.
$previousEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$javaVersion = (& $javaExe -version 2>&1 | Out-String)
$ErrorActionPreference = $previousEap
if ($javaVersion -notmatch 'version "25') {
    Write-Error "JAVA_HOME no apunta a un JDK 25: $javaVersion"
    exit 1
}

# JEP 493: desde Temurin 24 los archivos oficiales ya no traen `jmods`; sin ese
# directorio jpackage no puede crear el runtime de la imagen. Adoptium publica
# los jmods como descarga aparte (OpenJDK25U-jmods_...zip); ver README.
$jmodsDir = Join-Path $env:JAVA_HOME "jmods"
if (-not (Test-Path (Join-Path $jmodsDir "jdk.jlink.jmod"))) {
    Write-Error ("El JDK de JAVA_HOME no tiene jmods (JEP 493; en Temurin 24+ " +
        "se distribuyen aparte). Descarga el paquete 'jmods' de la misma versión " +
        "y extrae su contenido como carpeta jmods dentro de $env:JAVA_HOME. " +
        "Ver packaging/README.md, sección 'Requisitos'.")
    exit 1
}

if (-not $WinSW) {
    $WinSW = Join-Path $PSScriptRoot "winsw\winsw.exe"
}
$serviceXml = Join-Path $PSScriptRoot "winsw\LavaControlService.xml"

$jarPath    = (Resolve-Path $Jar).Path
$jarDir     = Split-Path $jarPath -Parent
$inputDir   = Join-Path $jarDir "jpackage-input"
$outputDir  = [System.IO.Path]::GetFullPath($OutputDir)

if (-not (Test-Path $outputDir)) {
    New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
}

# jpackage no sobrescribe una imagen existente: limpia la salida previa para
# que el script sea reejecutable.
$previousImage = Join-Path $outputDir "LavaControl"
if (Test-Path $previousImage) {
    Remove-Item -Path $previousImage -Recurse -Force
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
    # Spring Boot: el arranque real (Start-Class) está dentro de BOOT-INF/classes,
    # no en la raíz del jar; jpackage debe lanzar el JarLauncher del MANIFEST.
    "--main-class", "org.springframework.boot.loader.launch.JarLauncher",
    "--java-options", "-Xmx384m -XX:MaxMetaspaceSize=160m -Dfile.encoding=UTF-8",
    "--jlink-options", "--strip-debug --no-header-files --no-man-pages --bind-services",
    "--dest", $outputDir
)

Write-Host "Generando app-image con jpackage (JDK 25)..."
& $jpackage @jpackageArgs
if ($LASTEXITCODE -ne 0) {
    Write-Error "jpackage falló con código $LASTEXITCODE."
    exit $LASTEXITCODE
}

$imgDir = Join-Path $outputDir "LavaControl"
if (-not (Test-Path (Join-Path $imgDir "LavaControl.exe"))) {
    Write-Error "No se encontró $imgDir\LavaControl.exe tras jpackage."
    exit 1
}

# --- Servicio WinSW y carpetas de trabajo (todo junto a la app) -------------
# Se crean aquí para que la carpeta desplegada tenga el layout del runbook:
#   logs\     <- WinSW (out/err con rotación al arrancar)
#   tickets\  <- LAVA_TICKET_OUTPUT_DIR (PDF 80 mm, ADR-050)
#   tmp\      <- TEMP/TMP del servicio (no depende de C:\Windows\Temp)
foreach ($sub in "logs", "tickets", "tmp") {
    New-Item -ItemType Directory -Path (Join-Path $imgDir $sub) -Force | Out-Null
}

if (Test-Path $serviceXml) {
    Copy-Item -Path $serviceXml -Destination (Join-Path $imgDir "LavaControlService.xml") -Force
}
else {
    Write-Warning "No se encontró $serviceXml; la carpeta saldrá sin el XML del servicio."
}

if (Test-Path $WinSW) {
    Copy-Item -Path $WinSW -Destination (Join-Path $imgDir "LavaControlService.exe") -Force
    Write-Host "WinSW copiado como LavaControlService.exe."
}
else {
    Write-Warning ("WinSW no encontrado en '$WinSW'. La imagen se genera sin él: " +
        "guarda winsw.exe 2.14.2 en esa ruta (o pasa -WinSW) para un paquete " +
        "completo; ver packaging\README.md.")
}

# Verificación de loopback: en la PC destino no hay repo, sólo el paquete.
$loopbackScript = Join-Path (Split-Path $PSScriptRoot -Parent) "scripts\verify-loopback.ps1"
if (Test-Path $loopbackScript) {
    Copy-Item -Path $loopbackScript -Destination (Join-Path $imgDir "verify-loopback.ps1") -Force
}

# --- Resumen ----------------------------------------------------------------
$bytes = (Get-ChildItem $imgDir -Recurse -Force | Measure-Object -Property Length -Sum).Sum
Write-Host ""
Write-Host "=== App-image generada en $imgDir ==="
Write-Host ("Tamaño total: {0:N1} MB" -f ($bytes / 1MB))
Get-ChildItem $imgDir | Sort-Object Name | ForEach-Object {
    if ($_.PSIsContainer) {
        $sum = (Get-ChildItem $_.FullName -Recurse -Force -ErrorAction SilentlyContinue |
            Measure-Object -Property Length -Sum).Sum
        Write-Host ("  {0,-28} <dir>   {1,8:N1} MB" -f $_.Name, ($sum / 1MB))
    }
    else {
        Write-Host ("  {0,-28} file   {1,8:N2} MB" -f $_.Name, ($_.Length / 1MB))
    }
}
Write-Host ""
Write-Host "Siguiente paso: ver 'Instalación' en packaging\README.md."
