# Independently written OPPO Watch Bridge prototype.
# Direct javac/aapt2/d8/zipalign/apksigner build; no Gradle project is needed.
param(
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$AndroidSdk = $env:ANDROID_HOME,
    [string]$BuildToolsVersion = '37.0.0',
    [string]$ApiMavenBase = 'https://repo1.maven.org/maven2',
    # Optional output root. When set (or TIDECROSS_OUT_DIR is set), intermediate files go to
    # <out>/build and the signed APK + .sha256 go to <out>/dist instead of app/build and app/dist.
    [string]$OutDir = $env:TIDECROSS_OUT_DIR
)

$ErrorActionPreference = 'Stop'
$project = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$repo = (Resolve-Path -LiteralPath (Join-Path $project '..')).Path

# A workspace checkout may carry a local portable toolchain; normal clones use JAVA_HOME / ANDROID_HOME.
if (-not $JdkHome) {
    $candidate = Join-Path $project '..\..\..\.toolchain\jdk'
    if (Test-Path -LiteralPath $candidate) { $JdkHome = (Resolve-Path -LiteralPath $candidate).Path }
}
if (-not $AndroidSdk) {
    if ($env:ANDROID_SDK_ROOT) { $AndroidSdk = $env:ANDROID_SDK_ROOT }
    else {
        $candidate = Join-Path $project '..\..\..\.toolchain\android-sdk'
        if (Test-Path -LiteralPath $candidate) { $AndroidSdk = (Resolve-Path -LiteralPath $candidate).Path }
    }
}
if (-not $JdkHome) { throw 'JDK 17 not found. Set JAVA_HOME or pass -JdkHome.' }
if (-not $AndroidSdk) { throw 'Android SDK not found. Set ANDROID_HOME / ANDROID_SDK_ROOT or pass -AndroidSdk.' }
$env:JAVA_HOME = $JdkHome
$javac = Join-Path $JdkHome 'bin\javac.exe'
$keytool = Join-Path $JdkHome 'bin\keytool.exe'
$buildTools = Join-Path $AndroidSdk ('build-tools\' + $BuildToolsVersion)
$androidJar = Join-Path $AndroidSdk 'platforms\android-37.0\android.jar'
$python = (Get-Command python -ErrorAction Stop).Source

$apiVersion = '101.0.1'
$apiExpectedSha256 = '31ef4bd9d8e783354c0706ec29e5bd421011e73d20dbb01e08e9cf2658ba6047'
$apiDir = Join-Path $project 'libs\libxposed\api-101.0.1'
$apiAar = Join-Path $apiDir 'api-101.0.1.aar'
$apiJar = Join-Path $apiDir 'classes.jar'
$serviceVersion = '101.0.0'
$serviceExpectedSha256 = '3cc752c159422d83ed417f7406cbb4f4e69b68bf79009189529584b27f3f7802'
$serviceDir = Join-Path $project 'libs\libxposed\service-101.0.0'
$serviceAar = Join-Path $serviceDir 'service-101.0.0.aar'
$serviceJar = Join-Path $serviceDir 'classes.jar'
$interfaceVersion = '101.0.0'
$interfaceExpectedSha256 = 'cfc424e70c7457a8a26caf13b76fbec8e703398677d2ce3bc3da6d3f162e84f4'
$interfaceDir = Join-Path $project 'libs\libxposed\interface-101.0.0'
$interfaceAar = Join-Path $interfaceDir 'interface-101.0.0.aar'
$interfaceJar = Join-Path $interfaceDir 'classes.jar'
if (-not (Test-Path -LiteralPath $apiJar)) {
    if (-not (Test-Path -LiteralPath $apiAar)) {
        New-Item -ItemType Directory -Force -Path $apiDir | Out-Null
        $url = $ApiMavenBase.TrimEnd('/') + '/io/github/libxposed/api/' + $apiVersion + '/api-' + $apiVersion + '.aar'
        Write-Host "Downloading compile-only libxposed API from $url"
        & curl.exe -fsSL --retry 3 --max-time 120 $url -o $apiAar
        if ($LASTEXITCODE -ne 0) { throw "Failed to download libxposed API AAR (exit $LASTEXITCODE)." }
    }
    $hash = (Get-FileHash -LiteralPath $apiAar -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($hash -ne $apiExpectedSha256) { throw "libxposed AAR SHA-256 mismatch: $hash" }
    & $python (Join-Path $project 'tools\extract_aar.py') $apiAar $apiJar
    if ($LASTEXITCODE -ne 0) { throw 'Failed to extract classes.jar from libxposed AAR.' }
}

if (-not (Test-Path -LiteralPath $serviceJar)) {
    if (-not (Test-Path -LiteralPath $serviceAar)) {
        New-Item -ItemType Directory -Force -Path $serviceDir | Out-Null
        $url = $ApiMavenBase.TrimEnd('/') + '/io/github/libxposed/service/' + $serviceVersion + '/service-' + $serviceVersion + '.aar'
        Write-Host "Downloading libxposed service from $url"
        & curl.exe -fsSL --retry 3 --max-time 120 $url -o $serviceAar
        if ($LASTEXITCODE -ne 0) { throw "Failed to download libxposed service AAR (exit $LASTEXITCODE)." }
    }
    $hash = (Get-FileHash -LiteralPath $serviceAar -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($hash -ne $serviceExpectedSha256) { throw "libxposed service AAR SHA-256 mismatch: $hash" }
    & $python (Join-Path $project 'tools\extract_aar.py') $serviceAar $serviceJar
    if ($LASTEXITCODE -ne 0) { throw 'Failed to extract classes.jar from libxposed service AAR.' }
}

if (-not (Test-Path -LiteralPath $interfaceJar)) {
    if (-not (Test-Path -LiteralPath $interfaceAar)) {
        New-Item -ItemType Directory -Force -Path $interfaceDir | Out-Null
        $url = $ApiMavenBase.TrimEnd('/') + '/io/github/libxposed/interface/' + $interfaceVersion + '/interface-' + $interfaceVersion + '.aar'
        Write-Host "Downloading libxposed interface from $url"
        & curl.exe -fsSL --retry 3 --max-time 120 $url -o $interfaceAar
        if ($LASTEXITCODE -ne 0) { throw "Failed to download libxposed interface AAR (exit $LASTEXITCODE)." }
    }
    $hash = (Get-FileHash -LiteralPath $interfaceAar -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($hash -ne $interfaceExpectedSha256) { throw "libxposed interface AAR SHA-256 mismatch: $hash" }
    & $python (Join-Path $project 'tools\extract_aar.py') $interfaceAar $interfaceJar
    if ($LASTEXITCODE -ne 0) { throw 'Failed to extract classes.jar from libxposed interface AAR.' }
}

foreach ($required in @($javac, $keytool, $androidJar, $apiJar, $serviceJar, $interfaceJar, (Join-Path $buildTools 'aapt2.exe'), (Join-Path $buildTools 'd8.bat'), (Join-Path $buildTools 'zipalign.exe'), (Join-Path $buildTools 'apksigner.bat'))) {
    if (-not (Test-Path -LiteralPath $required)) { throw "Missing build tool: $required" }
}

if ($OutDir) {
    $outRoot = [IO.Path]::GetFullPath($OutDir)
    if (-not (Test-Path -LiteralPath $outRoot)) { New-Item -ItemType Directory -Force -Path $outRoot | Out-Null }
    $resolvedRoot = (Resolve-Path -LiteralPath $outRoot).Path
} else {
    $resolvedRoot = (Resolve-Path -LiteralPath $project).Path
}
$build = Join-Path $resolvedRoot 'build'
if (Test-Path -LiteralPath $build) {
    $resolvedBuild = (Resolve-Path -LiteralPath $build).Path
    if (-not $resolvedBuild.StartsWith($resolvedRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw "Refusing to clean unexpected path: $resolvedBuild" }
    Remove-Item -LiteralPath $resolvedBuild -Recurse -Force
}
$classesDir = New-Item -ItemType Directory -Force -Path (Join-Path $build 'classes')
$dexDir = New-Item -ItemType Directory -Force -Path (Join-Path $build 'dex')
$dist = New-Item -ItemType Directory -Force -Path (Join-Path $resolvedRoot 'dist')

$versionName = '1.3.0'
$versionCode = 40
$artifact = "Tidecross-v$versionName.apk"
$sources = @(Get-ChildItem -LiteralPath (Join-Path $project 'src') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
if ($sources.Count -eq 0) { throw 'No Java sources found.' }
Write-Host "Compiling $($sources.Count) Java source files against Android API 37 and compile-only libxposed API 101..."
& $javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -classpath "$androidJar;$apiJar;$serviceJar;$interfaceJar" -d $classesDir.FullName @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }

$resApk = Join-Path $build 'resources.apk'
$resZip = Join-Path $build 'compiled_res.zip'
$resDir = Join-Path $project 'res'
& (Join-Path $buildTools 'aapt2.exe') compile --dir $resDir -o $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed: $LASTEXITCODE" }
& (Join-Path $buildTools 'aapt2.exe') link -o $resApk -R $resZip --manifest (Join-Path $project 'AndroidManifest.xml') -I $androidJar --min-sdk-version 34 --target-sdk-version 37 --version-code $versionCode --version-name $versionName
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed: $LASTEXITCODE" }

$classesJar = Join-Path $build 'classes.jar'
& (Join-Path $JdkHome 'bin\jar.exe') cf $classesJar -C $classesDir.FullName .
if ($LASTEXITCODE -ne 0) { throw "jar failed: $LASTEXITCODE" }
& (Join-Path $buildTools 'd8.bat') --debug --min-api 34 --lib $androidJar --classpath $apiJar --output $dexDir.FullName $classesJar $serviceJar $interfaceJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed: $LASTEXITCODE" }
$dex = Join-Path $dexDir.FullName 'classes.dex'
if (-not (Test-Path -LiteralPath $dex)) { throw 'DEX was not generated.' }

$unsigned = Join-Path $build 'unsigned.apk'
$aligned = Join-Path $build 'aligned.apk'
$signed = Join-Path $dist $artifact
& $python (Join-Path $project 'tools\package_apk.py') $resApk $dex (Join-Path $project 'src\main\resources') $unsigned
if ($LASTEXITCODE -ne 0) { throw "package_apk.py failed: $LASTEXITCODE" }
& (Join-Path $buildTools 'zipalign.exe') -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed: $LASTEXITCODE" }

# Local development key only. Never commit keys/: each clone gets its own test identity.
# Production builders must replace this with their own protected release key and distribution process.
$keys = Join-Path $project 'keys'
New-Item -ItemType Directory -Force -Path $keys | Out-Null
$keystore = Join-Path $keys 'development.p12'
$pass = 'oppowatchdiag'
$alias = 'oppowatchdiag'
if (-not (Test-Path -LiteralPath $keystore)) {
    & $keytool -genkeypair -keystore $keystore -storetype PKCS12 -storepass $pass -keypass $pass -alias $alias -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=OPPO Watch Bridge Development, OU=Independent Research, O=Local Development Build, C=CN'
    if ($LASTEXITCODE -ne 0) { throw "keytool failed: $LASTEXITCODE" }
}
if (Test-Path -LiteralPath $signed) { Remove-Item -LiteralPath $signed -Force }
& (Join-Path $buildTools 'apksigner.bat') sign --ks $keystore --ks-key-alias $alias --ks-pass "pass:$pass" --key-pass "pass:$pass" --out $signed $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed: $LASTEXITCODE" }
& (Join-Path $buildTools 'apksigner.bat') verify --verbose --print-certs $signed
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed: $LASTEXITCODE" }
$sha = (Get-FileHash -LiteralPath $signed -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Host "APK: $signed"
Write-Host "SHA-256: $sha"
Set-Content -LiteralPath (Join-Path $dist ($artifact + '.sha256')) -Value ($sha + '  ' + $artifact) -Encoding ascii
