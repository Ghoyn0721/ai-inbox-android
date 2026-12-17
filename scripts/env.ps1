$env:JAVA_HOME = Join-Path $env:LOCALAPPDATA 'Java\temurin-17'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$bins = @("$env:JAVA_HOME\bin", "$env:ANDROID_HOME\platform-tools",
          "$env:ANDROID_HOME\build-tools\35.0.0", "$env:LOCALAPPDATA\Gradle\gradle-8.11.1\bin")
$env:PATH = (($bins + ($env:PATH -split ';')) | Select-Object -Unique) -join ';'
