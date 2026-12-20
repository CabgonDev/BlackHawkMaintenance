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
    [switch] $Retomar,
    [ValidatePattern('^[0-9]+\.[0-9]+\.[0-9]+$')]
    [string] $VersionName,
    [ValidateRange(1, 2147483647)]
    [int] $VersionCode,
    [switch] $ConfirmBuild,
    [switch] $NoUpload,
    [string] $ReleaseNotes
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$publisher = Join-Path $PSScriptRoot 'publish-apk-ota.ps1'
$versionFile = Join-Path $root 'app\version.properties'
$archive = Join-Path $root 'app\release\ota'
$backupRoot = 'C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups'
$signingConfigPath = Join-Path $PSScriptRoot 'release-signing-config.json'
if (-not (Test-Path -LiteralPath $signingConfigPath -PathType Leaf)) {
    throw "Falta la configuración de firma: $signingConfigPath"
}
$signingConfig = Get-Content -LiteralPath $signingConfigPath -Raw -Encoding UTF8 | ConvertFrom-Json
$expectedCertificate = ([string]$signingConfig.certificateSha256).Replace(':', '').ToLowerInvariant()
$buildToolsVersion = ([string]$signingConfig.buildToolsVersion).Trim()
if ($expectedCertificate -notmatch '^[a-f0-9]{64}$') {
    throw 'La huella de firma configurada debe tener 64 caracteres hexadecimales.'
}
if ($buildToolsVersion -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') {
    throw 'La versión de Build Tools configurada no es válida.'
}

function Confirm-BhmAction([string] $Question) {
    $answer = Read-Host "$Question [s/N]"
    return ($answer -match '^\s*(s|si|sí)\s*$')
}

function Write-BhmProgress([int] $Step, [int] $Total, [string] $Message) {
    Write-Host "[BHM-PROGRESS] $Step/$Total $Message"
}

function Normalize-BhmReleaseNotes([string] $Notes) {
    if ($null -eq $Notes) { return $null }
    $normalized = $Notes.Replace([Environment]::NewLine, [string][char]10).Replace([string][char]13, [string][char]10).Trim()
    if ([string]::IsNullOrWhiteSpace($normalized)) {
        throw 'Las notas de la versión no pueden estar vacías.'
    }
    if ($normalized.Length -gt 4000) {
        throw 'Las notas de la versión no pueden superar 4000 caracteres.'
    }
    return $normalized
}

function Read-BhmReleaseNotes([string] $Folder) {
    $path = Join-Path $Folder 'release-notes.txt'
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { return $null }
    $notes = [IO.File]::ReadAllText($path, [Text.Encoding]::UTF8).Trim()
    if ([string]::IsNullOrWhiteSpace($notes)) { return $null }
    return Normalize-BhmReleaseNotes $notes
}

function Test-BhmReleaseSigning {
    $propertiesPath = Join-Path $root 'keystore.properties'
    if (-not (Test-Path -LiteralPath $propertiesPath -PathType Leaf)) {
        throw "Falta la configuración local de firma: $propertiesPath"
    }
    try {
        $properties = ConvertFrom-StringData -StringData (Get-Content -LiteralPath $propertiesPath -Raw -Encoding UTF8)
    } catch {
        throw 'No se pudo leer la configuración local de firma.'
    }
    foreach ($name in @('storeFile', 'storePassword', 'keyAlias', 'keyPassword')) {
        if ([string]::IsNullOrWhiteSpace([string]$properties.$name)) {
            throw "Falta la propiedad de firma $name."
        }
    }
    $configuredStore = [string]$properties.storeFile
    $storeFile = if ([IO.Path]::IsPathRooted($configuredStore)) {
        [IO.Path]::GetFullPath($configuredStore)
    } else {
        [IO.Path]::GetFullPath((Join-Path (Join-Path $root 'app') $configuredStore))
    }
    if (-not (Test-Path -LiteralPath $storeFile -PathType Leaf)) {
        throw "No se encontró el keystore configurado: $storeFile"
    }
    $keytool = Get-Command keytool.exe -ErrorAction Stop
    $output = & $keytool.Source -list -v -keystore $storeFile -alias $properties.keyAlias -storepass $properties.storePassword -keypass $properties.keyPassword 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw 'No se pudo abrir el keystore configurado con el alias indicado.'
    }
    $match = [regex]::Match(($output -join [Environment]::NewLine), '(?im)^\s*SHA256:\s*([0-9A-F:]+)')
    if (-not $match.Success) {
        throw 'No se encontró la huella SHA-256 del certificado en el keystore.'
    }
    $actualCertificate = $match.Groups[1].Value.Replace(':', '').ToLowerInvariant()
    if ($actualCertificate -ne $expectedCertificate) {
        throw 'El keystore configurado no coincide con la huella de release esperada.'
    }
    Write-Host "[BHM-INFO] Keystore verificado. Alias $($properties.keyAlias), huella $actualCertificate, Build Tools $buildToolsVersion."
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

function New-BhmRelease($Version, [string] $Folder, [string] $PreviousHash, [string] $Notes, [bool] $NotesProvided) {
    if (Test-Path -LiteralPath $Folder) { throw "Ya existe $Folder. No se sobrescribirá." }
    Write-BhmProgress 2 8 "Validando keystore y certificado de release."
    Test-BhmReleaseSigning
    $stamp = [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss-fffZ')
    $backup = Join-Path $backupRoot "pre-version-$($Version.Code)-$stamp"
    Write-BhmProgress 3 8 "Creando respaldo de version.properties."
    New-Item -Path $backup -ItemType Directory | Out-Null
    Copy-Item -LiteralPath $versionFile -Destination $backup
    if ((Get-FileHash -LiteralPath "$backup\version.properties").Hash -ne $PreviousHash) {
        throw 'La versión cambió antes de iniciar la compilación.'
    }
    Write-Host "Respaldo de la versión anterior en $backup"
    Write-BhmProgress 4 8 "Ejecutando comprobaciones, pruebas y assembleProdRelease."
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
    Write-BhmProgress 5 8 "Validando firma, paquete y versión del APK generado."
    $verified = & $publisher -LocalOnly -ApkPath $built -VersionCode $Version.Code -ExpectedVersionName $Version.Name
    $metadata = Get-Content -LiteralPath "$apkDir\output-metadata.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($metadata.applicationId -cne 'com.cabgon.blackhawk' -or $metadata.variantName -cne 'prodRelease' -or
        $metadata.elements.Count -ne 1 -or $metadata.elements[0].outputFile -cne 'app-prod-release.apk' -or
        $metadata.elements[0].versionCode -ne $Version.Code -or $metadata.elements[0].versionName -cne $Version.Name) {
        throw 'Los metadatos de Gradle no corresponden al APK solicitado.'
    }
    $mapping = Join-Path $outputs 'mapping\prodRelease\mapping.txt'
    if ((Get-Item -LiteralPath $mapping).Length -eq 0) { throw 'Falta el mapping de R8.' }
    Write-BhmProgress 6 8 "Archivando APK, mapping, metadatos y hash."
    New-Item -Path $Folder -ItemType Directory | Out-Null
    $apk = Join-Path $Folder "release$($Version.Code).apk"
    Copy-Item -LiteralPath $built -Destination $apk
    Copy-Item -LiteralPath $mapping, "$apkDir\output-metadata.json" -Destination $Folder
    if ((Get-FileHash -LiteralPath $apk).Hash -ne $verified.Sha256) { throw 'El APK cambió durante la copia.' }
    Set-Content -LiteralPath "$Folder\sha256.txt" -Value $verified.Sha256 -Encoding ASCII
    if ($NotesProvided) {
        [IO.File]::WriteAllText(
            (Join-Path $Folder 'release-notes.txt'),
            $Notes,
            (New-Object Text.UTF8Encoding($false))
        )
    }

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
Write-BhmProgress 1 8 "Preparando la publicación interactiva."
if ($Simular) { Write-Host 'SIMULACIÓN. Solo se mostrarán la versión y los destinos.' }
$explicitVersion = $PSBoundParameters.ContainsKey('VersionName') -or $PSBoundParameters.ContainsKey('VersionCode')
if (!$explicitVersion -and !$Retomar -and !$Simular -and (Test-Path -LiteralPath "$archive\$($release.Code)\sha256.txt")) {
    $Retomar = Confirm-BhmAction '¿Quieres retomar el APK actual en lugar de generar uno nuevo?'
}
if (!$Retomar) {
    if ($explicitVersion) {
        if (-not $PSBoundParameters.ContainsKey('VersionName') -or -not $PSBoundParameters.ContainsKey('VersionCode')) {
            throw 'VersionName y VersionCode deben enviarse juntos.'
        }
        if ([version]$VersionName -le [version]$release.Name -or $VersionCode -le $release.Code) {
            throw "La nueva versión debe ser mayor que $($release.Name) y $($release.Code)."
        }
        $release = [pscustomobject]@{ Name = $VersionName; Code = $VersionCode }
    } else {
        $release = Read-BhmVersion $release.Name $release.Code
    }
}
$folder = Join-Path $archive ([string]$release.Code)
$apk = Join-Path $folder "release$($release.Code).apk"
$releaseNotesProvided = $PSBoundParameters.ContainsKey('ReleaseNotes')
if ($releaseNotesProvided) {
    $ReleaseNotes = Normalize-BhmReleaseNotes $ReleaseNotes
} elseif ($Retomar) {
    $ReleaseNotes = Read-BhmReleaseNotes $folder
    $releaseNotesProvided = $null -ne $ReleaseNotes
}
Write-Host "Versión $($release.Name) | Código $($release.Code) | prodRelease"
Write-Host "APK local: $apk"
if ($Simular) {
    Write-Host "Storage: gs://blackhawk-maintenance.firebasestorage.app/ai/stable/apk/release$($release.Code).apk"
    Write-Host "Firestore: ai_ota/channels, mínimo obligatorio si se activa: $($release.Code)"
    return
}
if (!$Retomar) {
    $buildApproved = $ConfirmBuild
    if (-not $buildApproved) {
        $buildApproved = Confirm-BhmAction '¿Generar el APK firmado y guardar la versión en el proyecto?'
    }
    if (-not $buildApproved) {
        Write-Host 'Cancelado. No se generó ninguna versión.'
        return
    }
    New-BhmRelease $release $folder $previousHash $ReleaseNotes $releaseNotesProvided
}
if (!(Test-Path -LiteralPath "$folder\sha256.txt" -PathType Leaf)) {
    throw 'No se encontró un APK archivado para retomar esta versión.'
}
Write-BhmProgress 7 8 "Comprobando el APK archivado antes de cualquier contacto con Firebase."
$identity = @{ ApkPath = $apk; VersionCode = $release.Code; ExpectedVersionName = $release.Name }
if ($releaseNotesProvided) {
    $identity.ReleaseNotes = $ReleaseNotes
}
$checked = & $publisher -LocalOnly @identity
if ($checked.Sha256 -ne (Get-Content -LiteralPath "$folder\sha256.txt" -Raw).Trim()) {
    throw 'El archivo ya no coincide con el APK original.'
}
Write-Host "Firma y versión verificadas. $($checked.Bytes) bytes. SHA-256: $($checked.Sha256)"
if ($NoUpload) {
    Write-BhmProgress 8 8 'APK local preparado. Firebase no fue contactado.'
    Write-Host 'APK conservado en el equipo. El asistente gráfico preguntará por la subida.'
    return
}
Write-Host "Destino: gs://blackhawk-maintenance.firebasestorage.app/ai/stable/apk/release$($release.Code).apk"
if (!(Confirm-BhmAction '¿Subir a Firebase Storage o verificar la copia si ya existe?')) {
    Write-Host 'APK conservado en el equipo. No se contactó con Firebase.'
    return
}
Write-Host 'Se comprobará el canal estable de blackhawk-maintenance. Para activarlo se pedirá otra confirmación.'
& $publisher -UploadAndPrompt @identity -ExpectedSha256 $checked.Sha256
Write-BhmProgress 8 8 "Flujo de publicación finalizado."
