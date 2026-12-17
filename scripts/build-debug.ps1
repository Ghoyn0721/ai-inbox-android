param([string]$ProxyHost, [ValidateRange(1,65535)][int]$ProxyPort)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    if (!(Test-Path 'local.properties')) {
        $sdk = $env:ANDROID_HOME.Replace('\','/')
        $escaped = -join ($sdk.ToCharArray() | ForEach-Object {
            if ([int]$_ -gt 127) { '\u{0:x4}' -f [int]$_ } else { $_ }
        })
        Set-Content -Path 'local.properties' -Encoding ASCII -Value "sdk.dir=$escaped"
    }
    if (!$ProxyHost -and !$ProxyPort -and $env:HTTPS_PROXY) {
        $address = $env:HTTPS_PROXY
        if ($address -notmatch '://') { $address = "http://$address" }
        $proxy = [Uri]$address
        $ProxyHost = $proxy.Host
        $ProxyPort = $proxy.Port
    }
    $flags = @('--no-daemon')
    if ($ProxyHost -or $ProxyPort) {
        if (!$ProxyHost -or !$ProxyPort) { throw 'Specify both ProxyHost and ProxyPort.' }
        foreach ($scheme in 'http','https') {
            $flags += "-D$scheme.proxyHost=$ProxyHost", "-D$scheme.proxyPort=$ProxyPort"
        }
    }
    if (!(Test-Path '.\gradlew.bat')) {
        & gradle.bat wrapper --gradle-version 8.11.1 @flags
        if ($LASTEXITCODE) { exit $LASTEXITCODE }
    }
    & .\gradlew.bat @flags ':core:contract:test' ':core:ai:test' ':app:testDebugUnitTest' ':app:assembleDebug'
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
