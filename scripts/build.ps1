# 蛋仔派对 165帧补丁 APK 构建脚本（Windows, JDK 21, build-tools 30.0.3）
# 现代 libxposed API 模块（META-INF/xposed）+ libxposed-service + Shizuku 双通道
# 输出 dist\EggFrameUnlock-v1.11.apk
$ErrorActionPreference = 'Stop'
$proj = Split-Path -Parent $PSScriptRoot
$JDK = 'D:\AndroidToolchain\jdk21\jdk-21.0.13+9'
$BT = 'D:\AndroidToolchain\android-sdk\build-tools\30.0.3'
$ANDROID_JAR = 'D:\AndroidToolchain\android-sdk\platforms\android-33\android.jar'

$javac = Join-Path $JDK 'bin\javac.exe'
$java = Join-Path $JDK 'bin\java.exe'
# libxposed-service/interface 是 Java 17 字节码（class file 61），build-tools 30.0.3 的 dx/d8 不支持，改用 cmdline-tools 自带的新版 D8
$d8Jar = 'D:\AndroidToolchain\android-sdk\cmdline-tools\latest\lib\r8.jar'
$apksignerJar = Join-Path $BT 'lib\apksigner.jar'
$aapt = Join-Path $BT 'aapt.exe'
$zipalign = Join-Path $BT 'zipalign.exe'

foreach ($p in @($javac, $java, $d8Jar, $apksignerJar, $aapt, $zipalign, $ANDROID_JAR)) {
    if (-not (Test-Path $p)) { throw "missing tool: $p" }
}

$libs = Join-Path $proj 'libs'
$shizukuJars = @(
    (Join-Path $libs 'api-13.1.5-classes.jar'),
    (Join-Path $libs 'provider-13.1.5-classes.jar'),
    (Join-Path $libs 'aidl-13.1.5-classes.jar'),
    (Join-Path $libs 'shared-13.1.5-classes.jar')
)
$libxposedRuntime = @(
    (Join-Path $libs 'service-102.0.0-classes.jar'),
    (Join-Path $libs 'interface-102.0.0-classes.jar')
)
$libxposedCompileOnly = @(
    (Join-Path $libs 'api-102.0.0-classes.jar'),
    (Join-Path $libs 'annotation-1.3.0.jar')
)
foreach ($j in ($shizukuJars + $libxposedRuntime + $libxposedCompileOnly)) {
    if (-not (Test-Path $j)) { throw "missing lib: $j" }
}

$build = Join-Path $proj 'build'
$stubOut = Join-Path $build 'stub'
$moduleOut = Join-Path $build 'module'
$dexOut = Join-Path $build 'dex'
foreach ($d in @($stubOut, $moduleOut, $dexOut)) {
    if (Test-Path $d) { Remove-Item -Recurse -Force $d }
    New-Item -ItemType Directory -Force -Path $d | Out-Null
}

$srcDir = Join-Path $proj 'src'
$stubFiles = @(Get-ChildItem (Join-Path $srcDir 'de') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
$moduleFiles = @(Get-ChildItem (Join-Path $srcDir 'com') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })

Write-Output '--- 1. javac legacy stubs ---'
& $javac -encoding UTF-8 --release 8 -cp "$ANDROID_JAR" -d $stubOut @stubFiles
if ($LASTEXITCODE -ne 0) { throw 'javac stub failed' }

Write-Output '--- 2. javac module + patcher + deps ---'
$cp = (@($ANDROID_JAR, $stubOut) + $shizukuJars + $libxposedRuntime + $libxposedCompileOnly) -join ';'
& $javac -encoding UTF-8 --release 8 -cp $cp -d $moduleOut @moduleFiles
if ($LASTEXITCODE -ne 0) { throw 'javac module failed' }

Write-Output '--- 3. d8 -> classes.dex ---'
$dexFile = Join-Path $dexOut 'classes.dex'
# 新版 D8 不接收目录输入：先把模块类打成 jar
$moduleJar = Join-Path $build 'module.jar'
if (Test-Path $moduleJar) { Remove-Item -Force $moduleJar }
& (Join-Path $JDK 'bin\jar.exe') cf $moduleJar -C $moduleOut .
if ($LASTEXITCODE -ne 0) { throw 'jar module failed' }
# libxposed api 是 compileOnly（由框架在运行时提供，不能打进 APK）；service/interface 必须打进
$d8Inputs = @($moduleJar) + $shizukuJars + $libxposedRuntime
& $java -cp $d8Jar com.android.tools.r8.D8 --min-api 26 --lib $ANDROID_JAR --output $dexOut @d8Inputs
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Output '--- 4. aapt package ---'
$manifest = Join-Path $srcDir 'AndroidManifest.xml'
$assetsDir = Join-Path $build 'assets'
# 旧版模块用 assets/xposed_init 声明入口；每次构建清空，避免旧入口被 -A 带进现代模块 APK
if (Test-Path $assetsDir) { Remove-Item -Recurse -Force $assetsDir }
New-Item -ItemType Directory -Force -Path $assetsDir | Out-Null
$resDir = Join-Path $srcDir 'res'
$baseApk = Join-Path $build 'base.apk'
if (Test-Path $baseApk) { Remove-Item -Force $baseApk }
& $aapt package -f -M $manifest -I $ANDROID_JAR -A $assetsDir -S $resDir -F $baseApk
if ($LASTEXITCODE -ne 0) { throw 'aapt package failed' }

Write-Output '--- 5. add classes.dex + modern module metadata ---'
Push-Location $dexOut
try {
    & $aapt add $baseApk 'classes.dex'
    if ($LASTEXITCODE -ne 0) { throw 'aapt add dex failed' }
} finally { Pop-Location }

# 现代 libxposed 模块声明（APK 根目录 META-INF/xposed/）
$metaDir = Join-Path $build 'meta'
$metaXposed = Join-Path $metaDir 'META-INF\xposed'
if (Test-Path $metaDir) { Remove-Item -Recurse -Force $metaDir }
New-Item -ItemType Directory -Force -Path $metaXposed | Out-Null
[System.IO.File]::WriteAllText((Join-Path $metaXposed 'module.prop'), "minApiVersion=102`ntargetApiVersion=102`nstaticScope=false`n")
[System.IO.File]::WriteAllText((Join-Path $metaXposed 'java_init.list'), "com.yg.eggy165.xposed.HookEntry`n")
[System.IO.File]::WriteAllText((Join-Path $metaXposed 'scope.list'), "com.netease.party`n")
Push-Location $metaDir
try {
    & $aapt add $baseApk 'META-INF/xposed/module.prop' 'META-INF/xposed/java_init.list' 'META-INF/xposed/scope.list'
    if ($LASTEXITCODE -ne 0) { throw 'aapt add metadata failed' }
} finally { Pop-Location }

$alignedApk = Join-Path $build 'aligned.apk'
if (Test-Path $alignedApk) { Remove-Item -Force $alignedApk }
& $zipalign -f 4 $baseApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Output '--- 6. sign ---'
$keystore = Join-Path $proj 'keystore\debug.keystore'
if (-not (Test-Path $keystore)) { throw "missing keystore: $keystore" }
$distDir = Join-Path $proj 'dist'
if (-not (Test-Path $distDir)) { New-Item -ItemType Directory -Force -Path $distDir | Out-Null }
$outApk = Join-Path $distDir 'EggFrameUnlock-v1.11.apk'
if (Test-Path $outApk) { Remove-Item -Force $outApk }

& $java -jar $apksignerJar sign --ks $keystore --ks-pass pass:android --key-pass pass:android `
    --ks-key-alias androiddebugkey --v1-signing-enabled true --v2-signing-enabled true `
    --out $outApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
& $java -jar $apksignerJar verify --verbose $outApk | Select-Object -First 8

if (-not (Test-Path $outApk)) { throw 'output apk missing' }
$fi = Get-Item $outApk
$sha = (Get-FileHash $outApk -Algorithm SHA256).Hash
Write-Output "OK: $($fi.FullName) ($($fi.Length) bytes)"
Write-Output "SHA256: $sha"
