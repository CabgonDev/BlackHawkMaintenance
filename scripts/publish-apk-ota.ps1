<#
.SYNOPSIS
Verifies and publishes a signed BlackHawk APK through the existing stable OTA.
.DESCRIPTION
Without -Apply, validates the APK and saves the exact cloud document, object
metadata, patch request, and rollback request under BHM Codex/backups. -Apply
uploads only a new immutable versioned object, independently downloads it, and
conditionally patches exactly five Firestore fields. No Firebase rules or
Functions are deployed. Rollback preserves the uploaded APK for recovery.
.EXAMPLE
.\scripts\publish-apk-ota.ps1 -VersionCode 561
.EXAMPLE
.\scripts\publish-apk-ota.ps1 -VersionCode 561 -Apply
.EXAMPLE
.\scripts\publish-apk-ota.ps1 -RollbackFrom 'C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v561-ota-<UTC>' -Apply
#>
[CmdletBinding(DefaultParameterSetName = 'Publish')]
param(
    [Parameter(Mandatory = $true, ParameterSetName = 'Publish')]
    [ValidateRange(1, 2147483647)]
    [int] $VersionCode,

    [Parameter(ParameterSetName = 'Publish')]
    [string] $ApkPath = 'app/build/outputs/apk/prod/release/app-prod-release.apk',

    [Parameter(Mandatory = $true, ParameterSetName = 'Rollback')]
    [string] $RollbackFrom,

    [switch] $Apply
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$projectRoot = 'C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance'
$backupRoot = 'C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups'
$projectId = 'blackhawk-maintenance'
$bucketName = 'blackhawk-maintenance.firebasestorage.app'
$expectedCertificate = '024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28'
$documentUrl = "https://firestore.googleapis.com/v1/projects/$projectId/databases/(default)/documents/ai_ota/channels"
$fieldPaths = @(
    'stable.minAppVersionCode',
    'stable.config.appApkVersionCode',
    'stable.config.appApkPath',
    'stable.config.appApkBytes',
    'stable.config.appApkSha256'
)
$utf8 = New-Object System.Text.UTF8Encoding($false)

function Write-Utf8([string] $Path, [string] $Text) {
    [System.IO.File]::WriteAllText($Path, $Text, $script:utf8)
}

function Write-Json([string] $Path, $Value) {
    Write-Utf8 $Path (ConvertTo-Json -InputObject $Value -Depth 100)
}

function Write-SnapshotChecksums([string] $Directory) {
    $lines = Get-ChildItem -LiteralPath $Directory -File |
        Where-Object Name -ne 'SHA256SUMS.txt' |
        Sort-Object Name |
        ForEach-Object { '{0}  {1}' -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant(), $_.Name }
    Write-Utf8 (Join-Path $Directory 'SHA256SUMS.txt') ($lines -join "`n")
}

function ConvertTo-CanonicalNode($Value) {
    if ($null -eq $Value) { return $null }
    if ($Value -is [System.Collections.IDictionary]) {
        $result = [ordered]@{}
        foreach ($key in @($Value.Keys | Sort-Object)) {
            $result[$key] = ConvertTo-CanonicalNode $Value[$key]
        }
        return $result
    }
    if ($Value -is [pscustomobject]) {
        $result = [ordered]@{}
        foreach ($property in @($Value.PSObject.Properties | Sort-Object Name)) {
            $result[$property.Name] = ConvertTo-CanonicalNode $property.Value
        }
        return $result
    }
    if ($Value -is [System.Collections.IEnumerable] -and $Value -isnot [string]) {
        $result = @()
        foreach ($entry in $Value) { $result += ,(ConvertTo-CanonicalNode $entry) }
        return ,$result
    }
    return $Value
}

function Get-UnchangedFieldsJson($Document) {
    $fields = ConvertFrom-Json (ConvertTo-Json -InputObject $Document.fields -Depth 100)
    $stable = $fields.stable.mapValue.fields
    $stable.PSObject.Properties.Remove('minAppVersionCode')
    $config = $stable.config.mapValue.fields
    @('appApkVersionCode', 'appApkPath', 'appApkBytes', 'appApkSha256') | ForEach-Object {
        $config.PSObject.Properties.Remove($_)
    }
    return ConvertTo-Json -InputObject (ConvertTo-CanonicalNode $fields) -Depth 100 -Compress
}

function Get-SelectedFieldsJson($Document) {
    $selected = New-SelectedFields $Document.fields.stable.mapValue.fields
    return ConvertTo-Json -InputObject (ConvertTo-CanonicalNode $selected) -Depth 100 -Compress
}

function Get-Document {
    $response = Invoke-WebRequest -UseBasicParsing -Method Get -Uri $script:documentUrl -Headers $script:headers
    return [pscustomobject]@{ Raw = [string]$response.Content; Document = ConvertFrom-Json $response.Content }
}

function Get-ObjectMetadata([string] $ObjectName) {
    $encodedName = [Uri]::EscapeDataString($ObjectName)
    $url = "https://storage.googleapis.com/storage/v1/b/$script:bucketName/o/${encodedName}?projection=full"
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Method Get -Uri $url -Headers $script:headers
        return [pscustomobject]@{ Exists = $true; Raw = [string]$response.Content; Metadata = ConvertFrom-Json $response.Content }
    } catch {
        if ($null -ne $_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 404) {
            return [pscustomobject]@{ Exists = $false; Raw = '{"exists":false}'; Metadata = $null }
        }
        throw
    }
}

function Get-SdkTool([string] $Name) {
    $sdkRoot = $env:ANDROID_HOME
    if ([string]::IsNullOrWhiteSpace($sdkRoot)) { $sdkRoot = "$env:LOCALAPPDATA\Android\Sdk" }
    $candidate = Get-ChildItem -LiteralPath (Join-Path $sdkRoot 'build-tools') -Directory |
        Sort-Object Name -Descending |
        ForEach-Object { Join-Path $_.FullName $Name } |
        Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } |
        Select-Object -First 1
    if (-not $candidate) { throw "Android SDK tool unavailable: $Name" }
    return $candidate
}

function Verify-Apk([string] $Path, [int] $ExpectedVersion, [string] $EvidencePrefix) {
    $signatureOutput = & $script:apksigner verify --print-certs $Path 2>&1
    if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed for $Path" }
    $signatureText = $signatureOutput -join "`n"
    Write-Utf8 "$EvidencePrefix-signature.txt" $signatureText
    $certificateDigests = [regex]::Matches($signatureText, '(?im)^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]+)')
    if ($certificateDigests.Count -ne 1 -or $certificateDigests[0].Groups[1].Value -ne $script:expectedCertificate) {
        throw 'The APK does not use the expected BlackHawk release certificate.'
    }
    $badgingOutput = & $script:aapt dump badging $Path 2>&1
    if ($LASTEXITCODE -ne 0) { throw "Cannot read APK identity for $Path" }
    $badgingText = $badgingOutput -join "`n"
    Write-Utf8 "$EvidencePrefix-badging.txt" $badgingText
    if ($badgingText -notmatch "(?m)^package: name='com\.cabgon\.blackhawk' versionCode='$ExpectedVersion' ") {
        throw "APK identity must be com.cabgon.blackhawk with versionCode $ExpectedVersion."
    }
    if ($badgingText -match '(?m)^application-debuggable') { throw 'Debug APK publication is forbidden.' }
}

function New-SelectedFields($StableFields) {
    $configFields = [ordered]@{}
    foreach ($key in @('appApkVersionCode', 'appApkPath', 'appApkBytes', 'appApkSha256')) {
        $value = $StableFields.config.mapValue.fields.$key
        if ($null -ne $value) { $configFields[$key] = $value }
    }
    $selectedStable = [ordered]@{ config = @{ mapValue = @{ fields = $configFields } } }
    if ($null -ne $StableFields.minAppVersionCode) {
        $selectedStable['minAppVersionCode'] = $StableFields.minAppVersionCode
    }
    return @{ fields = @{ stable = @{ mapValue = @{ fields = $selectedStable } } } }
}

function Invoke-ConditionalPatch($Payload, [string] $ExpectedUpdateTime) {
    $query = @($script:fieldPaths | ForEach-Object { 'updateMask.fieldPaths=' + [Uri]::EscapeDataString($_) })
    $query += 'currentDocument.updateTime=' + [Uri]::EscapeDataString($ExpectedUpdateTime)
    $url = $script:documentUrl + '?' + ($query -join '&')
    $body = $script:utf8.GetBytes((ConvertTo-Json -InputObject $Payload -Depth 100 -Compress))
    $response = Invoke-WebRequest -UseBasicParsing -Method Patch -Uri $url -Headers $script:headers -ContentType 'application/json; charset=utf-8' -Body $body
    return [pscustomobject]@{ Raw = [string]$response.Content; Document = ConvertFrom-Json $response.Content }
}

$actualRoot = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')).TrimEnd('\')
if ($actualRoot -ne $projectRoot) { throw "Run the script from the real project: $projectRoot" }
$gcloud = (Get-Command gcloud.cmd -ErrorAction Stop).Source
$tokenOutput = & $gcloud auth print-access-token --project $projectId
if ($LASTEXITCODE -ne 0) { throw 'Unable to obtain a local gcloud access token.' }
$accessToken = ($tokenOutput -join '').Trim()
if ([string]::IsNullOrWhiteSpace($accessToken)) { throw 'gcloud returned an empty access token.' }
$headers = @{ Authorization = "Bearer $accessToken" }

if ($PSCmdlet.ParameterSetName -eq 'Rollback') {
    $snapshot = [System.IO.Path]::GetFullPath($RollbackFrom).TrimEnd('\')
    if (-not $snapshot.StartsWith($backupRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Rollback must reference a BHM Codex recovery snapshot.'
    }
    $receipt = Get-Content -LiteralPath (Join-Path $snapshot 'publish-receipt.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    $rollbackPayload = Get-Content -LiteralPath (Join-Path $snapshot 'rollback-request.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    $current = Get-Document
    if ($current.Document.updateTime -ne $receipt.activatedUpdateTime) {
        throw 'The OTA document changed since this publication; automatic rollback is stopped.'
    }
    if (-not $Apply) {
        Write-Output "Rollback preflight passed. Apply with -RollbackFrom '$snapshot' -Apply. The uploaded object will be retained."
        exit 0
    }
    $rolledBack = Invoke-ConditionalPatch $rollbackPayload $receipt.activatedUpdateTime
    Write-Utf8 (Join-Path $snapshot 'channels-after-rollback.json') $rolledBack.Raw
    if ((Get-SelectedFieldsJson $rolledBack.Document) -ne (Get-SelectedFieldsJson $rollbackPayload)) {
        throw 'Rollback response does not match the previous APK metadata.'
    }
    if ((Get-UnchangedFieldsJson $current.Document) -ne (Get-UnchangedFieldsJson $rolledBack.Document)) {
        throw 'Unexpected change outside the five rollback fields; inspect the saved responses.'
    }
    Write-SnapshotChecksums $snapshot
    Write-Output "Rollback completed at $($rolledBack.Document.updateTime). APK objects were retained."
    exit 0
}

$resolvedApk = if ([System.IO.Path]::IsPathRooted($ApkPath)) {
    [System.IO.Path]::GetFullPath($ApkPath)
} else { [System.IO.Path]::GetFullPath((Join-Path $projectRoot $ApkPath)) }
if (-not $resolvedApk.StartsWith($projectRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'The release APK must be inside the real Android project.'
}
if (-not (Test-Path -LiteralPath $resolvedApk -PathType Leaf)) { throw "APK is missing: $resolvedApk" }
$apksigner = Get-SdkTool 'apksigner.bat'
$aapt = Get-SdkTool 'aapt.exe'
$snapshotName = 'pre-v{0}-ota-{1}' -f $VersionCode, [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss-fffZ')
$snapshot = Join-Path $backupRoot $snapshotName
New-Item -ItemType Directory -Path $snapshot -Force | Out-Null
Verify-Apk $resolvedApk $VersionCode (Join-Path $snapshot 'local-apk')
$apkBytes = (Get-Item -LiteralPath $resolvedApk).Length
$apkSha256 = (Get-FileHash -LiteralPath $resolvedApk -Algorithm SHA256).Hash.ToLowerInvariant()
$apkMd5 = [Convert]::ToBase64String([System.Security.Cryptography.MD5]::Create().ComputeHash([System.IO.File]::ReadAllBytes($resolvedApk)))
$targetName = "ai/stable/apk/release$VersionCode.apk"
$targetUrl = "gs://$bucketName/$targetName"
$before = Get-Document
Write-Utf8 (Join-Path $snapshot 'channels-before.json') $before.Raw
$stable = $before.Document.fields.stable.mapValue.fields
if ($null -eq $stable.config.mapValue.fields) { throw 'The stable config is missing; refusing to replace it.' }
if ([long]$stable.minAppVersionCode.integerValue -le 0 -or
    [long]$stable.config.mapValue.fields.appApkVersionCode.integerValue -le 0) {
    throw 'The active OTA version metadata is invalid; publication is stopped.'
}
if ([long]$stable.minAppVersionCode.integerValue -gt $VersionCode -or
    [long]$stable.config.mapValue.fields.appApkVersionCode.integerValue -gt $VersionCode) {
    throw 'The requested APK would lower the active OTA version.'
}
$previousName = [string]$stable.config.mapValue.fields.appApkPath.stringValue
if (-not $previousName.StartsWith('ai/stable/apk/', [StringComparison]::Ordinal)) {
    throw 'The active APK path is outside the supported Storage prefix.'
}
$previousObject = Get-ObjectMetadata $previousName
if (-not $previousObject.Exists) { throw 'The previous active APK is missing; rollback is unavailable.' }
Write-Utf8 (Join-Path $snapshot 'previous-apk-object.json') $previousObject.Raw
$targetBefore = Get-ObjectMetadata $targetName
Write-Utf8 (Join-Path $snapshot 'target-object-before.json') $targetBefore.Raw
if ($targetBefore.Exists -and
    ([long]$targetBefore.Metadata.size -ne $apkBytes -or $targetBefore.Metadata.md5Hash -ne $apkMd5)) {
    throw 'The target object already exists with different content; it will not be overwritten.'
}
$payload = @{ fields = @{ stable = @{ mapValue = @{ fields = @{
    minAppVersionCode = @{ integerValue = [string]$VersionCode }
    config = @{ mapValue = @{ fields = @{
        appApkVersionCode = @{ integerValue = [string]$VersionCode }
        appApkPath = @{ stringValue = $targetName }
        appApkBytes = @{ integerValue = [string]$apkBytes }
        appApkSha256 = @{ stringValue = $apkSha256 }
    } } }
} } } } }
Write-Json (Join-Path $snapshot 'publish-request.json') $payload
Write-Json (Join-Path $snapshot 'rollback-request.json') (New-SelectedFields $stable)
Write-Json (Join-Path $snapshot 'publication-intent.json') @{
    project = $projectId; bucket = $bucketName; target = $targetName
    localApk = $resolvedApk; versionCode = $VersionCode; bytes = $apkBytes
    sha256 = $apkSha256; md5 = $apkMd5; expectedUpdateTime = $before.Document.updateTime
    fieldPaths = $fieldPaths; previousObjectGeneration = $previousObject.Metadata.generation
}
if (-not $Apply) {
    Write-SnapshotChecksums $snapshot
    Write-Output "Preflight passed: versionCode=$VersionCode bytes=$apkBytes sha256=$apkSha256"
    Write-Output "Snapshot: $snapshot"
    Write-Output "Target: $targetUrl"
    Write-Output 'No cloud writes performed. Run the same command with -Apply after validation.'
    exit 0
}
if ((Get-FileHash -LiteralPath $resolvedApk -Algorithm SHA256).Hash.ToLowerInvariant() -ne $apkSha256) {
    throw 'The local APK changed after preflight; publication is stopped.'
}
if (-not $targetBefore.Exists) {
    & $gcloud storage cp $resolvedApk $targetUrl --project $projectId --if-generation-match=0 `
        --content-type=application/vnd.android.package-archive --cache-control=no-cache `
        "--custom-metadata=sha256=$apkSha256,versionCode=$VersionCode"
    if ($LASTEXITCODE -ne 0) { throw 'Immutable Storage upload failed; Firestore was not changed.' }
}
$targetAfter = Get-ObjectMetadata $targetName
Write-Utf8 (Join-Path $snapshot 'target-object-after.json') $targetAfter.Raw
if (-not $targetAfter.Exists -or [long]$targetAfter.Metadata.size -ne $apkBytes -or $targetAfter.Metadata.md5Hash -ne $apkMd5) {
    throw 'Storage metadata does not match the APK; Firestore was not changed.'
}
$downloadedApk = Join-Path $snapshot "downloaded-release$VersionCode.apk"
$versionedTargetUrl = $targetUrl + '#' + $targetAfter.Metadata.generation
& $gcloud storage cp $versionedTargetUrl $downloadedApk --project $projectId
if ($LASTEXITCODE -ne 0) { throw 'Independent Storage download failed; Firestore was not changed.' }
if ((Get-FileHash -LiteralPath $downloadedApk -Algorithm SHA256).Hash.ToLowerInvariant() -ne $apkSha256) {
    throw 'Independent download SHA-256 mismatch; Firestore was not changed.'
}
Verify-Apk $downloadedApk $VersionCode (Join-Path $snapshot 'downloaded-apk')
$targetBeforeActivation = Get-ObjectMetadata $targetName
if (-not $targetBeforeActivation.Exists -or $targetBeforeActivation.Metadata.generation -ne $targetAfter.Metadata.generation) {
    throw 'The Storage object generation changed during verification; Firestore was not changed.'
}
$activated = Invoke-ConditionalPatch $payload $before.Document.updateTime
Write-Utf8 (Join-Path $snapshot 'channels-after.json') $activated.Raw
Write-Json (Join-Path $snapshot 'publish-receipt.json') @{
    activatedUpdateTime = $activated.Document.updateTime
    target = $targetName; targetGeneration = $targetAfter.Metadata.generation
    versionCode = $VersionCode; bytes = $apkBytes; sha256 = $apkSha256
    snapshot = $snapshot
}
if ((Get-UnchangedFieldsJson $before.Document) -ne (Get-UnchangedFieldsJson $activated.Document)) {
    throw 'Unexpected change outside the five APK fields; inspect the snapshots and rollback receipt.'
}
if ((Get-SelectedFieldsJson $activated.Document) -ne (Get-SelectedFieldsJson $payload)) {
    throw 'The activation response does not match the verified APK metadata; inspect the rollback receipt.'
}
$verified = Get-Document
Write-Utf8 (Join-Path $snapshot 'channels-verified.json') $verified.Raw
if ($verified.Document.updateTime -ne $activated.Document.updateTime -or
    (Get-SelectedFieldsJson $verified.Document) -ne (Get-SelectedFieldsJson $payload)) {
    throw 'The OTA document changed after activation; inspect the saved responses before retrying.'
}
Write-SnapshotChecksums $snapshot
Write-Output "OTA activated at $($activated.Document.updateTime): versionCode=$VersionCode bytes=$apkBytes sha256=$apkSha256"
Write-Output "Snapshot: $snapshot"
Write-Output "Rollback: .\scripts\publish-apk-ota.ps1 -RollbackFrom '$snapshot' -Apply"
