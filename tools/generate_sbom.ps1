[CmdletBinding()]
param(
    [string]$LockFile = (Join-Path $PSScriptRoot '..\app\gradle.lockfile'),
    [string]$OutputFile = (Join-Path $PSScriptRoot '..\docs\sbom\v5.0.3-dependencies.spdx.json'),
    [string]$AppVersion = '5.0.3'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $LockFile -PathType Leaf)) {
    throw "Gradle lockfile not found: $LockFile"
}

$packages = [System.Collections.Generic.List[object]]::new()
foreach ($line in Get-Content -LiteralPath $LockFile) {
    if ([string]::IsNullOrWhiteSpace($line) -or $line.StartsWith('#')) { continue }
    $coordinate = $line.Split('=')[0].Trim()
    $parts = $coordinate.Split(':', 3)
    if ($parts.Count -ne 3) { continue }
    $group = $parts[0]
    $name = $parts[1]
    $version = $parts[2]
    $purl = "pkg:maven/$group/$name@$version"
    $packages.Add([ordered]@{
        SPDXID = "SPDXRef-Package-$($packages.Count + 1)"
        name = "${group}:$name"
        versionInfo = $version
        downloadLocation = 'NOASSERTION'
        filesAnalyzed = $false
        externalRefs = @([ordered]@{
            referenceCategory = 'PACKAGE-MANAGER'
            referenceType = 'purl'
            referenceLocator = $purl
        })
    })
}

$outputParent = Split-Path -Parent $OutputFile
New-Item -ItemType Directory -Path $outputParent -Force | Out-Null
$applicationPackage = [ordered]@{
    SPDXID = 'SPDXRef-Package-Application'
    name = 'BlackHawkMaintenance'
    versionInfo = $AppVersion
    downloadLocation = 'https://github.com/CabgonDev/BlackHawkMaintenance'
    filesAnalyzed = $false
}
$relationships = [System.Collections.Generic.List[object]]::new()
$relationships.Add([ordered]@{
    spdxElementId = 'SPDXRef-DOCUMENT'
    relationshipType = 'DESCRIBES'
    relatedSpdxElement = 'SPDXRef-Package-Application'
})
foreach ($package in $packages) {
    $relationships.Add([ordered]@{
        spdxElementId = 'SPDXRef-Package-Application'
        relationshipType = 'DEPENDS_ON'
        relatedSpdxElement = $package.SPDXID
    })
}
$document = [ordered]@{
    spdxVersion = 'SPDX-2.3'
    dataLicense = 'CC0-1.0'
    SPDXID = 'SPDXRef-DOCUMENT'
    name = "BlackHawkMaintenance-$AppVersion-dependencies"
    documentNamespace = "https://github.com/CabgonDev/BlackHawkMaintenance/sbom/$AppVersion"
    creationInfo = [ordered]@{
        created = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
        creators = @('Tool: BlackHawkMaintenance generate_sbom.ps1')
    }
    documentDescribes = @('SPDXRef-Package-Application')
    packages = @($applicationPackage) + @($packages)
    relationships = @($relationships)
}
$document | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath $OutputFile -Encoding UTF8
Write-Output "Wrote $($packages.Count) packages to $OutputFile"
