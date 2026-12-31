# Run with Windows PowerShell 5.1 or PowerShell 7 on Windows. Environment changes are local to this script.
[CmdletBinding()]
param(
    [ValidateSet('All','Test','Lint','Build','Sign')]
    [string]$Task = 'All',
    [switch]$Offline,
    [string]$Sdk = 'E:\AndroidSDK',
    [string]$GradleCache = 'E:\GradleCache',
    [string]$SigningDirectory = (Join-Path $Sdk '.android\tewi-signing')
)
$ErrorActionPreference = 'Stop'
$original = @{}
foreach ($name in 'ANDROID_HOME','ANDROID_USER_HOME','GRADLE_USER_HOME','TS3X_CI_MAVEN_MIRROR','JAVA_HOME','TEWI_APK_PASS') {
    $original[$name] = [Environment]::GetEnvironmentVariable($name)
}
function Invoke-TewiGradle {
    param([string[]]$Tasks)
    $flags = @('-I','tools/tewi-preload.gradle','--console=plain','--max-workers=6','--continue')
    if ($Offline) { $flags += '--offline' }
    & .\gradlew.bat @flags @Tasks
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed ($LASTEXITCODE) $Tasks" }
}
function New-TewiSignedApk {
    $folder = 'app\build\outputs\apk\release'
    $unsigned = Join-Path $folder 'app-release-unsigned.apk'
    $signed = Join-Path $folder 'Tewi-Voice.apk'
    $signer = Join-Path $Sdk 'build-tools\34.0.0\apksigner.bat'
    if (!(Test-Path -LiteralPath $unsigned)) { throw 'Run -Task Build first.' }
    $key = Join-Path $SigningDirectory 'tewi.p12'
    $secret = Join-Path $SigningDirectory 'password.dpapi'
    if (!(Test-Path -LiteralPath $SigningDirectory)) {
        New-Item -ItemType Directory -Path $SigningDirectory | Out-Null
        $bytes = [byte[]]::new(32)
        $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
        $env:TEWI_APK_PASS = [Convert]::ToBase64String($bytes)
        $env:TEWI_APK_PASS | ConvertTo-SecureString -AsPlainText -Force |
            ConvertFrom-SecureString | Set-Content -LiteralPath $secret -Encoding ascii
        & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -storetype PKCS12 -keystore $key -alias tewi-voice `
            -storepass:env TEWI_APK_PASS -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Tewi Voice'
        if ($LASTEXITCODE -ne 0) { throw 'Key generation failed. Check the signing directory.' }
    } else {
        if (!(Test-Path -LiteralPath $key) -or !(Test-Path -LiteralPath $secret)) {
            throw 'Incomplete signing directory. Restore the original key and password file before updating.'
        }
        $secure = Get-Content -LiteralPath $secret | ConvertTo-SecureString
        $env:TEWI_APK_PASS = [Net.NetworkCredential]::new('', $secure).Password
    }
    & $signer sign --ks $key --ks-key-alias tewi-voice --ks-pass env:TEWI_APK_PASS --out $signed $unsigned
    if ($LASTEXITCODE -ne 0) { throw 'APK signing failed.' }
    $env:TEWI_APK_PASS = $null
    & $signer verify --verbose --print-certs $signed
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
    & "$Sdk\build-tools\34.0.0\zipalign.exe" -c 4 $signed
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment verification failed.' }
    Get-FileHash -Algorithm SHA256 -LiteralPath $signed
}
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if ($env:OS -ne 'Windows_NT') { throw 'Run with Windows PowerShell 5.1 or PowerShell 7 on Windows.' }
    $env:ANDROID_HOME = $Sdk
    $env:ANDROID_USER_HOME = Join-Path $Sdk '.android'
    $env:GRADLE_USER_HOME = $GradleCache
    $env:TS3X_CI_MAVEN_MIRROR = 'true'
    if (!$env:JAVA_HOME) { $env:JAVA_HOME = Split-Path (Split-Path (Get-Command javac.exe).Source) }
    if ($Task -in 'All','Test') { Invoke-TewiGradle @(':protocol:test',':ts3j:test',':app:testDebugUnitTest') }
    if ($Task -in 'All','Lint') { Invoke-TewiGradle @(':app:lintDebug',':app:lintRelease') }
    if ($Task -in 'All','Build') { Invoke-TewiGradle @(':app:assembleDebug',':app:assembleRelease') }
    if ($Task -in 'All','Sign') { New-TewiSignedApk }
} finally {
    foreach ($name in $original.Keys) { [Environment]::SetEnvironmentVariable($name, $original[$name]) }
    Pop-Location
}
