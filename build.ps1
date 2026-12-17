#Requires -Version 7.4
# Local debug builds only. Keep the signing directory private and out of Git.
param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Tools,
    [string]$Platform
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$sdk = $env:ANDROID_HOME ? $env:ANDROID_HOME : $env:ANDROID_SDK_ROOT
if (!$Jdk) { throw 'Set JAVA_HOME to JDK 17 or specify -Jdk.' }
if (!$sdk -and (!$Tools -or !$Platform)) {
    throw 'Set ANDROID_HOME or ANDROID_SDK_ROOT, or specify both -Tools and -Platform.'
}
if (!$Tools) { $Tools = Join-Path $sdk 'build-tools/36.0.0' }
if (!$Platform) { $Platform = Join-Path $sdk 'platforms/android-36' }
$bin = Join-Path $Jdk 'bin'
$androidJar = Join-Path $Platform 'android.jar'
$boot = $androidJar + [IO.Path]::PathSeparator + "$Tools/core-lambda-stubs.jar"
$signer = Join-Path $Tools 'lib/apksigner.jar'
foreach ($file in $androidJar, $signer, "$Tools/core-lambda-stubs.jar", "$Tools/lib/d8.jar") {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing SDK file: $file" }
}

$build = Join-Path $PSScriptRoot 'build'
$apk = Join-Path $build 'IMS-Watch-debug.apk'
$keys = Join-Path $build 'debug-signing'
$key = Join-Path $keys 'debug.p12'
$password = Join-Path $keys 'debug.pass'
New-Item -ItemType Directory -Force -Path $build, $keys | Out-Null

# Use an isolated scratch directory to avoid packaging stale classes.
$name = 'tmp-' + [guid]::NewGuid().ToString('N')
$tmp = (New-Item -ItemType Directory -Path (Join-Path $build $name)).FullName
try {
    New-Item -ItemType Directory -Path "$tmp/gen", "$tmp/classes", "$tmp/dex" | Out-Null
    & "$Tools/aapt2" compile --dir "$PSScriptRoot/res" -o "$tmp/res.zip"
    & "$Tools/aapt2" link -o "$tmp/app.apk" --manifest "$PSScriptRoot/AndroidManifest.xml" `
        -I $androidJar --java "$tmp/gen" "$tmp/res.zip"

    $sources = (Get-ChildItem -LiteralPath "$PSScriptRoot/src", "$tmp/gen" -Filter '*.java' -Recurse -File).FullName
    & "$bin/javac" -encoding UTF-8 -source 8 -target 8 -bootclasspath $boot -d "$tmp/classes" $sources
    & "$bin/jar" cf "$tmp/classes.jar" -C "$tmp/classes" .
    & "$bin/java" -cp "$Tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 34 `
        --lib $androidJar --output "$tmp/dex" "$tmp/classes.jar"
    & "$bin/jar" uf "$tmp/app.apk" -C "$tmp/dex" classes.dex
    & "$Tools/zipalign" -f -P 16 4 "$tmp/app.apk" "$tmp/aligned.apk"

    # Both files are local to this checkout. Reuse the key so updates work with adb install -r.
    if (!$IsWindows) {
        [IO.File]::SetUnixFileMode($keys, [IO.UnixFileMode]'UserRead, UserWrite, UserExecute')
    }
    if (!(Test-Path -LiteralPath $password)) {
        if (Test-Path -LiteralPath $key) { throw 'Missing password file for existing debug keystore.' }
        [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) |
            Set-Content -LiteralPath $password -Encoding ascii
    }
    if (!(Test-Path -LiteralPath $key)) {
        & "$bin/keytool" -genkeypair -keystore $key -storetype PKCS12 -alias imswatch `
            -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=IMS Watch Debug' -storepass:file $password
    }
    & "$bin/java" -jar $signer sign --ks $key --ks-key-alias imswatch --ks-pass "file:$password" `
        --v4-signing-enabled false --out "$tmp/signed.apk" "$tmp/aligned.apk"
    & "$bin/java" -jar $signer verify --print-certs "$tmp/signed.apk"
    Copy-Item -LiteralPath "$tmp/signed.apk" -Destination $apk -Force
    Get-FileHash -LiteralPath $apk -Algorithm SHA256 | Format-List Path, Hash
} finally {
    $actual = (Resolve-Path -LiteralPath $tmp).Path
    if ($actual -eq (Join-Path (Resolve-Path -LiteralPath $build).Path $name)) {
        Remove-Item -LiteralPath $actual -Recurse -Force
    }
}
