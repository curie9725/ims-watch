#Requires -Version 7.4
# Standalone parser and alert tests. No Android SDK or connected device required.
param([string]$Jdk = $env:JAVA_HOME)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if (!$Jdk) { throw 'Set JAVA_HOME to JDK 17 or specify -Jdk.' }

$out = Join-Path $PSScriptRoot 'build/tests'
New-Item -ItemType Directory -Force -Path $out | Out-Null
& "$Jdk/bin/javac" -encoding UTF-8 --release 8 -d $out `
    "$PSScriptRoot/src/cn/local/imswatch/Reading.java" "$PSScriptRoot/tests/ReadingTest.java"
& "$Jdk/bin/java" -cp $out cn.local.imswatch.ReadingTest
