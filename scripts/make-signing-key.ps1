# Creates the key that signs the app's release APK, outside the repository.
#
#   .\scripts\make-signing-key.ps1             asks you for a password (typed twice, not shown)
#   .\scripts\make-signing-key.ps1 -Generate   makes up a long random password instead
#
# Writes two files to %USERPROFILE%\.manhwarec (never to the repository):
#   manhwarec-release.p12    the key itself
#   keystore.properties      where the key is and its password, read by Gradle when it builds the release APK
#
# Keep a copy of that folder somewhere safe (a USB stick, your cloud drive or password manager).
# Every update of the app must be signed with this same key; without it, a new version can't be
# installed over the old one, only after uninstalling it (which deletes the library on the phone
# unless you export a backup first).

param(
    [string]$Dir = (Join-Path $env:USERPROFILE ".manhwarec"),
    [switch]$Generate
)
$ErrorActionPreference = "Stop"

$keystore = Join-Path $Dir "manhwarec-release.p12"
$props = Join-Path $Dir "keystore.properties"
if (Test-Path $keystore) {
    Write-Host "A key already exists: $keystore"
    Write-Host "Not replacing it: a new key would stop updates installing over the app."
    exit 1
}

# keytool comes with the JDK.
$javaHome = $env:JAVA_HOME
if (-not $javaHome -or -not (Test-Path (Join-Path $javaHome "bin\keytool.exe"))) {
    $javaHome = Get-ChildItem (Join-Path $env:USERPROFILE ".jdks") -Directory -Filter "jdk-21*" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
}
$keytool = Join-Path $javaHome "bin\keytool.exe"
if (-not (Test-Path $keytool)) { Write-Host "Couldn't find keytool (part of JDK 21). Set JAVA_HOME and try again."; exit 1 }

if ($Generate) {
    $chars = [char[]]"ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    $bytes = New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $password = -join ($bytes | ForEach-Object { $chars[$_ % $chars.Length] })
} else {
    Write-Host "Choose a password for the app's signing key (at least 8 characters). It isn't shown as you type."
    while ($true) {
        $a = Read-Host "Password" -AsSecureString
        $b = Read-Host "Same password again" -AsSecureString
        $p1 = [System.Net.NetworkCredential]::new("", $a).Password
        $p2 = [System.Net.NetworkCredential]::new("", $b).Password
        if ($p1 -cne $p2) { Write-Host "Those don't match; try again."; continue }
        if ($p1.Length -lt 8) { Write-Host "Use at least 8 characters."; continue }
        if ($p1 -notmatch '^[\x21-\x7E][\x20-\x7E]*[\x21-\x7E]$') {
            Write-Host "Use only letters, digits, punctuation and inner spaces (no accented letters, no space at either end)."; continue
        }
        $password = $p1
        break
    }
}

New-Item -ItemType Directory -Force $Dir | Out-Null
# Handed to keytool through an environment variable of this window only, so it never appears on a command line.
$env:MR_KS_PW = $password
try {
    & $keytool -genkeypair -keystore $keystore -storetype PKCS12 -alias manhwarec -keyalg RSA -keysize 4096 `
        -validity 36500 -dname "CN=Manhwa Recommender" -storepass:env MR_KS_PW -keypass:env MR_KS_PW
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
} finally {
    Remove-Item Env:MR_KS_PW -ErrorAction SilentlyContinue
}

# .properties files treat a backslash as special, so it's written doubled.
$escaped = $password.Replace("\", "\\")
$storePath = $keystore.Replace("\", "/")
@(
    "# Release signing for Manhwa Recommender. Keep this folder safe and private; never put it in the repository."
    "storeFile=$storePath"
    "storePassword=$escaped"
    "keyAlias=manhwarec"
) | Set-Content -Path $props -Encoding ascii

Write-Host ""
Write-Host "Done. The key and its settings are in $Dir"
Write-Host "Back up that folder now (USB stick, cloud drive or password manager): every app update needs this key."
