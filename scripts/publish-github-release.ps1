param(
    [Parameter(Mandatory = $true)]
    [string]$Version,
    [string]$Notes = "",
    [string]$CommitMessage = ""
)

$ErrorActionPreference = 'Stop'

# Resolve base user profile when invoked from an isolated profile directory (e.g. .profiles/<id>)
$detectedProfile = $env:USERPROFILE
if ($detectedProfile -match '^(.*?)\\\.profiles\\') {
    $baseProfile = $Matches[1]
    if (Test-Path (Join-Path $baseProfile 'AppData\Roaming\GitHub CLI')) {
        $env:USERPROFILE = $baseProfile
        $env:APPDATA = Join-Path $baseProfile 'AppData\Roaming'
        $env:LOCALAPPDATA = Join-Path $baseProfile 'AppData\Local'
    }
}

$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot

$cleanVer = $Version.Trim().TrimStart('v', 'V')
$tag = "v$cleanVer"
$apkPath = Join-Path $repoRoot "apk\JoelVDL-$tag.apk"
$shaPath = "$apkPath.sha256"

if (-not (Test-Path $apkPath)) {
    throw "APK not found: $apkPath"
}

$sha = (Get-FileHash -Path $apkPath -Algorithm SHA256).Hash.ToLowerInvariant()
Set-Content -Path $shaPath -Value "$sha  JoelVDL-$tag.apk" -Encoding ASCII

# Stage and audit for accidental secrets or local personal paths
git add -A
$staged = git diff --cached --name-only
$forbidden = $staged | Where-Object {
    ($_ -match '(^|/)apk/') -or
    ($_ -match '(^|/)\.kotlin/') -or
    ($_ -match '(^|/)\.gradle/') -or
    ($_ -match '(^|/)local\.properties$') -or
    ($_ -match '\.(keystore|jks)$')
}
if (@($forbidden).Count -gt 0) {
    throw ("Refusing to commit forbidden files: " + ($forbidden -join ', '))
}

$diffText = git diff --cached
if ($diffText -match '([A-Za-z]:\\Users\\|[A-Za-z]:/Users/|gho_[A-Za-z0-9]{20,}|ghp_[A-Za-z0-9]{20,})') {
    throw "Refusing to commit: detected potential personal path or token in staged diff!"
}

$hasChanges = -not [string]::IsNullOrWhiteSpace((git status --porcelain))
if ($hasChanges) {
    $msg = if ([string]::IsNullOrWhiteSpace($CommitMessage)) { "Release JoelVDL $tag" } else { $CommitMessage }
    git commit -m $msg
}

git push -u origin main

$releaseNotes = if ([string]::IsNullOrWhiteSpace($Notes)) { "JoelVDL $tag`n`nSHA-256: ``$sha``" } else { "$Notes`n`nSHA-256: ``$sha``" }
$existingRelease = $false
try {
    gh release view $tag -R joelting02-sys/JoelVDL *> $null
    if ($LASTEXITCODE -eq 0) { $existingRelease = $true }
} catch {
    $existingRelease = $false
}

if ($existingRelease) {
    gh release upload $tag $apkPath $shaPath --clobber -R joelting02-sys/JoelVDL
    gh release edit $tag --title "JoelVDL $tag" --notes $releaseNotes -R joelting02-sys/JoelVDL
} else {
    gh release create $tag $apkPath $shaPath --title "JoelVDL $tag" --notes $releaseNotes -R joelting02-sys/JoelVDL
}

Write-Output "PUBLISHED_TAG=$tag"
Write-Output "PUBLISHED_SHA256=$sha"
