<#
.SYNOPSIS
Genera un APK prodRelease y ofrece subirlo y activar la OTA en pasos separados.
.EXAMPLE
.\scripts\nueva-version.ps1 -Simular
.EXAMPLE
.\scripts\nueva-version.ps1 -Retomar
#>
[CmdletBinding(DefaultParameterSetName = 'Build')]
param(
    [Parameter(ParameterSetName = 'Build')]
    [switch] $Simular,
    [Parameter(Mandatory = $true, ParameterSetName = 'Resume')]
    [switch] $Retomar
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$publisher = Join-Path $PSScriptRoot 'publish-apk-ota.ps1'
$versionFile = Join-Path $root 'app\version.properties'
$archive = Join-Path $root 'app\release\ota'
$backupRoot = 'C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups'

function Confirm-BhmAction([string] $Question) {
    $answer = Read-Host "$Question [s/N]"
    return ($answer -match '^\s*(s|si|sí)\s*$')
}

function Read-BhmVersion([string] $Name, [int] $Code) {
    $parts = $Name.Split('.')
    $suggestedName = '{0}.{1}.{2}' -f $parts[0], $parts[1], (1L + [long]$parts[2])
    if ($Code -eq [int]::MaxValue) { throw 'Se agotó el rango de versionCode.' }
    while ($true) {
        $inputName = (Read-Host "Número de versión (versionName) [$suggestedName]").Trim()
        if (!$inputName) { $inputName = $suggestedName }
        $version = $null
        if ($inputName -match '^[0-9]+\.[0-9]+\.[0-9]+$' -and
            [version]::TryParse($inputName, [ref]$version) -and $version -gt [version]$Name) { break }
        Write-Host "Usa tres números separados por puntos y una versión mayor que $Name."
    }
    $suggestedCode = $Code + 1
    while ($true) {
        $inputCode = (Read-Host "Código interno (versionCode) [$suggestedCode]").Trim()
        if (!$inputCode) { $inputCode = [string]$suggestedCode }
        $newCode = 0
        if ($inputCode -match '^[1-9][0-9]*$' -and [int]::TryParse($inputCode, [ref]$newCode) -and
            $newCode -gt $Code) { break }
        Write-Host "Usa un entero entre $suggestedCode y 2147483647."
    }
    return [pscustomobject]@{ Name = $inputName; Code = $newCode }
}

function New-BhmRelease($Version, [string] $Folder, [string] $PreviousHash) {
    if (Test-Path -LiteralPath $Folder) { throw "Ya existe $Folder. No se sobrescribirá." }
    $stamp = [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss-fffZ')
    $backup = Join-Path $backupRoot "pre-version-$($Version.Code)-$stamp"
    New-Item -Path $backup -ItemType Directory | Out-Null
    Copy-Item -LiteralPath $versionFile -Destination $backup
    if ((Get-FileHash -LiteralPath "$backup\version.properties").Hash -ne $PreviousHash) {
        throw 'La versión cambió antes de iniciar la compilación.'
    }
    Write-Host "Respaldo de la versión anterior en $backup"
    Push-Location -LiteralPath $root
    try {
        & .\gradlew.bat :app:check :app:lint :app:test :app:assembleProdRelease `
            "-PbhmVersionName=$($Version.Name)" "-PbhmVersionCode=$($Version.Code)" `
            --no-daemon --console=plain --dependency-verification strict
        if ($LASTEXITCODE -ne 0) { throw 'Falló Gradle. La versión del proyecto sigue sin cambios.' }
    } finally { Pop-Location }

    $outputs = Join-Path $root 'app\build\outputs'
    $apkDir = Join-Path $outputs 'apk\prod\release'
    $built = Join-Path $apkDir 'app-prod-release.apk'
    $verified = & $publisher -LocalOnly -ApkPath $built -VersionCode $Version.Code -ExpectedVersionName $Version.Name
    $metadata = Get-Content -LiteralPath "$apkDir\output-metadata.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($metadata.applicationId -cne 'com.cabgon.blackhawk' -or $metadata.variantName -cne 'prodRelease' -or
        $metadata.elements.Count -ne 1 -or $metadata.elements[0].outputFile -cne 'app-prod-release.apk' -or
        $metadata.elements[0].versionCode -ne $Version.Code -or $metadata.elements[0].versionName -cne $Version.Name) {
        throw 'Los metadatos de Gradle no corresponden al APK solicitado.'
    }
    $mapping = Join-Path $outputs 'mapping\prodRelease\mapping.txt'
    if ((Get-Item -LiteralPath $mapping).Length -eq 0) { throw 'Falta el mapping de R8.' }
    New-Item -Path $Folder -ItemType Directory | Out-Null
    $apk = Join-Path $Folder "release$($Version.Code).apk"
    Copy-Item -LiteralPath $built -Destination $apk
    Copy-Item -LiteralPath $mapping, "$apkDir\output-metadata.json" -Destination $Folder
    if ((Get-FileHash -LiteralPath $apk).Hash -ne $verified.Sha256) { throw 'El APK cambió durante la copia.' }
    Set-Content -LiteralPath "$Folder\sha256.txt" -Value $verified.Sha256 -Encoding ASCII

    # El candidato ya se verificó. Evitar pisar una edición simultánea del proyecto.
    $pending = Join-Path $Folder 'version.properties'
    $text = "versionName=$($Version.Name)`nversionCode=$($Version.Code)`n"
    [IO.File]::WriteAllText($pending, $text, [Text.Encoding]::ASCII)
    if ((Get-FileHash -LiteralPath $versionFile).Hash -ne $PreviousHash) {
        throw "La versión del proyecto cambió durante la compilación. Revisa el APK de $Folder."
    }
    [IO.File]::Replace($pending, $versionFile, "$Folder\version-anterior.properties")
    Write-Host "Versión guardada en $versionFile"
}

if ($root -ne 'C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance') {
    throw 'Abre el asistente desde el proyecto original BlackHawkMaintenance.'
}
$previousHash = (Get-FileHash -LiteralPath $versionFile).Hash
$current = ConvertFrom-StringData -StringData (Get-Content -LiteralPath $versionFile -Raw -Encoding UTF8)
if ($current.versionName -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$' -or
    $current.versionCode -notmatch '^[1-9][0-9]*$') { throw 'Revisa app/version.properties.' }
$release = [pscustomobject]@{ Name = $current.versionName; Code = [int]$current.versionCode }
Write-Host "BlackHawkMaintenance | Versión actual $($release.Name) | Código $($release.Code)"
if ($Simular) { Write-Host 'SIMULACIÓN. Solo se mostrarán la versión y los destinos.' }
if (!$Retomar -and !$Simular -and (Test-Path -LiteralPath "$archive\$($release.Code)\sha256.txt")) {
    $Retomar = Confirm-BhmAction '¿Quieres retomar el APK actual en lugar de generar uno nuevo?'
}
if (!$Retomar) {
    $release = Read-BhmVersion $release.Name $release.Code
}
$folder = Join-Path $archive ([string]$release.Code)
$apk = Join-Path $folder "release$($release.Code).apk"
Write-Host "Versión $($release.Name) | Código $($release.Code) | prodRelease"
Write-Host "APK local: $apk"
if ($Simular) {
    Write-Host "Storage: gs://blackhawk-maintenance.firebasestorage.app/ai/stable/apk/release$($release.Code).apk"
    Write-Host "Firestore: ai_ota/channels, mínimo obligatorio si se activa: $($release.Code)"
    return
}
if (!$Retomar) {
    if (!(Confirm-BhmAction '¿Generar el APK firmado y guardar la versión en el proyecto?')) {
        Write-Host 'Cancelado. No se generó ninguna versión.'
        return
    }
    New-BhmRelease $release $folder $previousHash
}
if (!(Test-Path -LiteralPath "$folder\sha256.txt" -PathType Leaf)) {
    throw 'No se encontró un APK archivado para retomar esta versión.'
}
$identity = @{ ApkPath = $apk; VersionCode = $release.Code; ExpectedVersionName = $release.Name }
$checked = & $publisher -LocalOnly @identity
if ($checked.Sha256 -ne (Get-Content -LiteralPath "$folder\sha256.txt" -Raw).Trim()) {
    throw 'El archivo ya no coincide con el APK original.'
}
Write-Host "Firma y versión verificadas. $($checked.Bytes) bytes. SHA-256: $($checked.Sha256)"
Write-Host "Destino: gs://blackhawk-maintenance.firebasestorage.app/ai/stable/apk/release$($release.Code).apk"
if (!(Confirm-BhmAction '¿Subir a Firebase Storage o verificar la copia si ya existe?')) {
    Write-Host 'APK conservado en el equipo. No se contactó con Firebase.'
    return
}
Write-Host 'Se comprobará el canal estable de blackhawk-maintenance. Para activarlo se pedirá otra confirmación.'
& $publisher -UploadAndPrompt @identity -ExpectedSha256 $checked.Sha256
