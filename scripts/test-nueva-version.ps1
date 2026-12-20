# Pruebas de integración sin red, firma real, Firebase ni cambios en app/version.properties.
$ErrorActionPreference = 'Stop'
$project = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$work = Join-Path $project ("app\build\version-assistant\test-" + [guid]::NewGuid().ToString('N'))
$sdk = "$work\sdk\build-tools\36.1.0"
$output = "$work\app\build\outputs"
$apkDir = "$output\apk\prod\release"
$mapping = "$output\mapping\prodRelease"
New-Item -ItemType Directory -Path "$work\scripts", $sdk, $apkDir, $mapping | Out-Null

function Assert-BhmTest($Condition, $Message) {
    if (!$Condition) { throw "FALLO: $Message" }
    Write-Host "OK  $Message"
}

# Solo las dos copias de prueba usan rutas aisladas y herramientas falsas.
foreach ($file in 'nueva-version.ps1', 'publish-apk-ota.ps1') {
    $text = Get-Content -LiteralPath (Join-Path $PSScriptRoot $file) -Raw -Encoding UTF8
    $text = $text.Replace('C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance', $work)
    $text = $text.Replace('C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups', "$work\backups")
    $text = $text.Replace('aapt.exe','aapt.cmd').Replace('gcloud.cmd','bhm-qa-no-cloud.cmd')
    $text = $text.Replace('https://firestore.googleapis.com','https://firestore.invalid')
    $text = $text.Replace('https://storage.googleapis.com','https://storage.invalid')
    if ($file -eq 'nueva-version.ps1') {
        # La prueba usa APK y herramientas ficticias, por lo que no requiere un keystore real.
        $text = $text.Replace('function Test-BhmReleaseSigning {', 'function Test-BhmReleaseSigning { return')
    }
    [IO.File]::WriteAllText("$work\scripts\$file", $text, [Text.Encoding]::UTF8)
}
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'release-signing-config.json') -Destination "$work\scripts\release-signing-config.json"
$assistant = "$work\scripts\nueva-version.ps1"
$versionFile = "$work\app\version.properties"
Set-Content $versionFile -Value "versionName=6.00.0`nversionCode=6000" -Encoding ASCII
Set-Content "$work\gradlew.bat" -Encoding ASCII -Value '@echo %* > build-args.txt','@exit /b 0'
Set-Content "$apkDir\app-prod-release.apk" -Encoding ASCII -Value 'fixture'
Set-Content "$apkDir\output-metadata.json" -Encoding ASCII -Value '{"applicationId":"com.cabgon.blackhawk","variantName":"prodRelease","elements":[{"outputFile":"app-prod-release.apk","versionCode":6001,"versionName":"6.00.1"}]}'
Set-Content "$mapping\mapping.txt" -Encoding ASCII -Value 'fixture'
Set-Content "$sdk\apksigner.bat" -Encoding ASCII -Value '@echo Signer #1 certificate SHA-256 digest: 024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28'
Set-Content "$sdk\aapt.cmd" -Encoding ASCII -Value "@echo package: name='com.cabgon.blackhawk' versionCode='6001' versionName='6.00.1'"

$state = @{
    uploads = 0; downloads = 0; patches = 0; progressEvents = 0; generation = 42; network = 0; expectNotes = $false
    doc = @{ updateTime = '2026-12-10T12:00:00.123456Z'; fields = @{
        beta = @{ stringValue = 'sin cambios' }
        stable = @{ mapValue = @{ fields = @{
            minAppVersionCode = @{ integerValue = '6000' }
            config = @{ mapValue = @{ fields = @{
                appApkVersionCode = @{ integerValue = '6000' }
                appApkPath = @{ stringValue = 'ai/stable/apk/release6000.apk' }
                releaseNotes = @{ stringValue = 'Notas anteriores' }
                other = @{ stringValue = 'conservar' }
            } } }
        } } }
    } }
}
function Get-Command([string] $Name) {
    if ($Name -ne 'bhm-qa-no-cloud.cmd') { throw 'Comando inesperado' }
    $state.network++
    return @{ Source = 'Invoke-BhmCloudStub' }
}
function Invoke-BhmCloudStub {
    if ($args[0] -eq 'auth') { return 'fixture' }
    if ($args[0] -ne 'storage' -or $args[1] -ne 'cp') { throw 'Operación inesperada' }
    if ($args[2] -notlike 'gs://*') { throw 'La carga legacy de gcloud no debe usarse' }
    if ($args[2] -notlike '*release6001.apk#42') { throw 'Generación inesperada' }
    $state.downloads++
    Copy-Item -LiteralPath $state.file -Destination $args[3]
    if ($state.corrupt) { Add-Content -LiteralPath $args[3] -Value 'alterado' }
}
function Invoke-WebRequest([switch] $UseBasicParsing, $Method, $Uri, $Headers, $ContentType, $Body, $MaximumRedirection) {
    if ($Uri.StartsWith('https://storage.invalid/')) {
        if ($Method -eq 'Post' -and $Uri -like '*uploadType=resumable*') {
            if ($Uri -notlike '*ifGenerationMatch=0*release6001.apk*') { throw 'Carga resumable sin precondición' }
            $state.uploads++
            $state.uploadFile = "$work\upload-buffer.apk"
            Remove-Item -LiteralPath $state.uploadFile -Force -ErrorAction SilentlyContinue
            return @{ Headers = @{ Location = 'https://storage.invalid/upload-session' }; StatusCode = 200; Content = '{}' }
        }
        if ($Method -eq 'Put' -and $Uri -eq 'https://storage.invalid/upload-session') {
            $stream = [IO.File]::Open($state.uploadFile, [IO.FileMode]::Append, [IO.FileAccess]::Write, [IO.FileShare]::Read)
            try {
                $bytes = [byte[]]$Body
                $stream.Write($bytes, 0, $bytes.Length)
            } finally {
                $stream.Dispose()
            }
            $state.progressEvents++
            $range = [string]$Headers['Content-Range']
            $total = [long](($range -split '/')[1])
            if ((Get-Item -LiteralPath $state.uploadFile).Length -ge $total) {
                $state.file = $state.uploadFile
                return @{ Headers = @{}; StatusCode = 200; Content = '{}' }
            }
            return @{ Headers = @{}; StatusCode = 308; Content = '{}' }
        }
        $object = @{ generation = [string]$state.generation }
        if ($Uri -like '*release6001.apk*') {
            if (!$state.file) {
                $error404 = [Exception]::new('missing')
                $error404 | Add-Member -NotePropertyName Response -NotePropertyValue @{StatusCode=404}
                throw $error404
            }
            $object.size = (Get-Item $state.file).Length
            $object.md5Hash = [Convert]::ToBase64String([Security.Cryptography.MD5]::Create().ComputeHash([IO.File]::ReadAllBytes($state.file)))
        }
        return @{ Content = ($object | ConvertTo-Json) }
    }
    if (!$Uri.StartsWith('https://firestore.invalid/') -or $Uri -notlike '*/documents/ai_ota/channels*') {
        throw 'Destino imprevisto'
    }
    if ($Method -eq 'Patch') {
        $expectedMaskCount = if ($state.expectNotes) { 6 } else { 5 }
        if ($state.downloads -lt 1 -or $Uri -notlike '*currentDocument.updateTime=2026-12-10T12%3A00%3A00.123456Z*' -or
            [regex]::Matches($Uri, 'updateMask.fieldPaths=').Count -ne $expectedMaskCount) { throw 'PATCH sin verificar' }
        $state.patches++
        $payload = [Text.Encoding]::UTF8.GetString($Body) | ConvertFrom-Json
        $change = $payload.fields.stable.mapValue.fields
        $stable = $state.doc.fields.stable.mapValue.fields
        $stable.minAppVersionCode = $change.minAppVersionCode
        foreach ($key in 'appApkVersionCode','appApkPath','appApkBytes','appApkSha256') {
            $stable.config.mapValue.fields[$key] = $change.config.mapValue.fields.$key
        }
        if ($state.expectNotes) {
            $stable.config.mapValue.fields.releaseNotes = $change.config.mapValue.fields.releaseNotes
        }
        $state.doc.updateTime = '2026-12-12T12:00:00Z'
    }
    return @{ Content = ($state.doc | ConvertTo-Json -Depth 30) }
}
function Read-Host([string] $Prompt) {
    if ($state.answers.Count -eq 0) { throw "Pregunta inesperada: $Prompt" }
    if ($state.swap -and $Prompt -like '*ACTIVAR 6001*') { $state.generation++ }
    return $state.answers.Dequeue()
}
function Invoke-BhmScenario([string[]] $Answers, [switch] $Resume, [switch] $Preview) {
    $state.answers = [Collections.Generic.Queue[string]]::new($Answers)
    if ($Resume) { & $assistant -Retomar *> $null }
    else { & $assistant -Simular:$Preview *> $null }
    if ($state.answers.Count) { throw 'Faltaron preguntas del asistente' }
}

$previousSdk = $env:ANDROID_HOME
try {
    $env:ANDROID_HOME = "$work\sdk"
    Invoke-BhmScenario @('incorrecta','6.00.0','6.01.0','0','6000','6010') -Preview
    Invoke-BhmScenario @('','','')
    Assert-BhmTest (!(Test-Path "$work\build-args.txt") -and !$state.network) 'Simular, rechazar entradas inválidas y cancelar sin compilar'
    $buildNotesFixture = 'Notas archivadas desde la compilación'
    & $assistant -VersionName 6.00.1 -VersionCode 6001 -ConfirmBuild -NoUpload -ReleaseNotes $buildNotesFixture *> $null
    $archivedBuildNotes = [IO.File]::ReadAllText("$work\app\release\ota\6001\release-notes.txt", [Text.Encoding]::UTF8).Trim()
    Assert-BhmTest ($archivedBuildNotes -eq $buildNotesFixture) 'Archivar notas al generar una nueva versión'
    Remove-Item "$work\app\release\ota\6001" -Recurse -Force
    Set-Content $versionFile -Value @('versionName=6.00.0','versionCode=6000') -Encoding ASCII
    Set-Content "$work\gradlew.bat" -Encoding ASCII -Value '@exit /b 1'
    try { Invoke-BhmScenario @('','','s'); throw 'Se aceptó una compilación fallida' }
    catch { if ($_.Exception.Message -notlike '*Falló Gradle*') { throw } }
    Set-Content "$work\gradlew.bat" -Encoding ASCII -Value '@echo %* > build-args.txt','@exit /b 0'
    try { Invoke-BhmScenario @('6.00.2','6001','s'); throw 'Se aceptó un nombre distinto' }
    catch { if ($_.Exception.Message -notlike '*APK versionName must be*') { throw } }
    Assert-BhmTest ((Get-Content $versionFile -Raw) -match 'versionCode=6000' -and !$state.network) 'Gradle fallido o APK equivocado conservan la versión anterior'
    Invoke-BhmScenario @('','','s','n')
    Assert-BhmTest ((Get-Content "$work\build-args.txt" -Raw) -match 'bhmVersionName=6.00.1 .*bhmVersionCode=6001' -and
        (Get-Content $versionFile -Raw) -match 'versionCode=6001' -and !$state.network) 'Aceptar sugerencias y guardar sin conexión'
    $notesFixture = 'Notas de prueba para la versión 6.00.1'
    Set-Content "$work\app\release\ota\6001\release-notes.txt" -Value $notesFixture -Encoding UTF8
    $state.expectNotes = $true
    Invoke-BhmScenario @('s','') -Resume
    Assert-BhmTest ($state.uploads -eq 1 -and $state.downloads -eq 1 -and $state.progressEvents -gt 0 -and !$state.patches) 'Subir por bloques, informar progreso y verificar sin activar con Enter'
    Invoke-BhmScenario @('s','ACTIVAR 6000') -Resume
    Assert-BhmTest ($state.uploads -eq 1 -and !$state.patches) 'Reutilizar el objeto y rechazar una confirmación equivocada'
    $state.corrupt = $true
    try { Invoke-BhmScenario @('s') -Resume; throw 'No se detectó la corrupción' }
    catch { if ($_.Exception.Message -notlike '*SHA-256 mismatch*') { throw } }
    Assert-BhmTest (!$state.patches) 'Descarga corrupta bloqueada antes de Firestore'
    $state.corrupt = $false
    $state.swap = $true
    try { Invoke-BhmScenario @('s','ACTIVAR 6001') -Resume; throw 'Se aceptó una generación diferente' }
    catch { if ($_.Exception.Message -notlike '*generation changed*') { throw } }
    Assert-BhmTest (!$state.patches) 'Cambio de objeto durante la confirmación bloqueado'
    $state.swap = $false
    $state.generation = 42
    Invoke-BhmScenario @('s','ACTIVAR 6001') -Resume
    $saved = $state.doc.fields.stable.mapValue.fields
    Assert-BhmTest ($state.patches -eq 1 -and $saved.minAppVersionCode.integerValue -eq '6001' -and
        $saved.config.mapValue.fields.appApkPath.stringValue -eq 'ai/stable/apk/release6001.apk' -and
        $saved.config.mapValue.fields.releaseNotes.stringValue -eq $notesFixture -and
        $saved.config.mapValue.fields.other.stringValue -eq 'conservar') 'Activar APK y notas preservando los demás campos'
    try { Invoke-BhmScenario @('s') -Resume; throw 'Se permitió repetir la activación' }
    catch { if ($_.Exception.Message -notlike '*ya está en el canal estable*') { throw } }
    Assert-BhmTest ($state.patches -eq 1 -and $state.uploads -eq 1) 'Evitar volver a publicar la versión activa'
} finally {
    $env:ANDROID_HOME = $previousSdk
}
