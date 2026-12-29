# Build NPK Calculator APK without Gradle/Android Studio.
# Requires: JDK 17+, Android SDK (platforms;android-35, build-tools;34.0.0)
param(
    [string]$Sdk = "C:\dev\android-sdk",
    [string]$Project = "C:\dev\NPKCalculatorAndroid",
    [string]$ApiLevel = "35"
)

$ErrorActionPreference = "Stop"
$Bt = Join-Path $Sdk "build-tools\35.0.0"
$Platform = Join-Path $Sdk "platforms\android-$ApiLevel\android.jar"
$Src = Join-Path $Project "app\src\main"
$Out = Join-Path $Project "build"
$VerFile = Join-Path $Project "version.txt"
$VersionCode = 127
if (Test-Path $VerFile) { $VersionCode = [int](Get-Content $VerFile) + 1 }
Set-Content -Path $VerFile -Value $VersionCode
Write-Host "versionCode = $VersionCode"

if (!(Test-Path $Bt)) { throw "build-tools not found: $Bt" }
if (!(Test-Path $Platform)) { throw "platform not found: $Platform" }

New-Item -ItemType Directory -Force "$Out\classes", "$Out\dex" | Out-Null

Write-Host "1/6 aapt2 compile"
& "$Bt\aapt2.exe" compile --dir "$Src\res" -o "$Out\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "2/6 aapt2 link"
New-Item -ItemType Directory -Force "$Out\gen" | Out-Null
& "$Bt\aapt2.exe" link -o "$Out\app.unsigned.apk" `
    -I "$Platform" `
    --manifest "$Src\AndroidManifest.xml" `
    --java "$Out\gen" `
    -A "$Src\assets" `
    --min-sdk-version 21 --target-sdk-version 35 `
    --version-code $VersionCode --version-name 1.28 `
    "$Out\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "3/6 javac"
$sources = Get-ChildItem "$Src\java" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$sources += Get-ChildItem "$Out\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
# ?????????????? ???????????????????? (libs\*.aar, libs\*.jar ??? ???????????????? ML Kit OCR)
if (Test-Path "$Project\libs") {
    & python (Join-Path $Project "build\merge_libs.py")
    if ($LASTEXITCODE -ne 0) { throw "merge_libs failed" }
}
$Cp = $Platform
if (Test-Path "$Out\libs_cp") { $Cp = "$Platform;$Out\libs_cp\*" }
& javac -encoding UTF-8 -source 8 -target 8 -nowarn `
    -bootclasspath "$Platform;$Bt\core-lambda-stubs.jar" `
    -classpath "$Cp" `
    -d "$Out\classes" `
    @($sources | ForEach-Object { "`"$_`"" })
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "4/6 d8"
& jar cf "$Out\classes.jar" -C "$Out\classes" .
if ($LASTEXITCODE -ne 0) { throw "jar failed" }
$dexInputs = @("$Out\classes.jar")
if (Test-Path "$Out\libs_cp") { $dexInputs += Get-ChildItem "$Out\libs_cp" -Filter *.jar | ForEach-Object { $_.FullName } }
& "$Bt\d8.bat" --release --min-api 21 --lib "$Platform" --output "$Out\dex" @($dexInputs | ForEach-Object { "`"$_`"" })
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "5/6 pack classes.dex (resources.arsc stored)"
$PyCode = @'
import sys, os, zipfile
src, dst = sys.argv[1], sys.argv[2]
dex_dir, ext_assets, ext_jni = sys.argv[3], sys.argv[4], sys.argv[5]
zin = zipfile.ZipFile(src)
zout = zipfile.ZipFile(dst, "w")
for item in zin.infolist():
    data = zin.read(item.filename)
    name = item.filename
    if name == "resources.arsc":
        zi = zipfile.ZipInfo(name, item.date_time)
        zi.compress_type = zipfile.ZIP_STORED
        zout.writestr(zi, data)
    else:
        zout.writestr(name, data)
# ?????? dex (classes.dex, classes2.dex, ...)
dexes = sorted(f for f in os.listdir(dex_dir) if f.endswith(".dex"))
for i, d in enumerate(dexes):
    zout.write(os.path.join(dex_dir, d), d, zipfile.ZIP_DEFLATED)
print("dex files:", dexes)
# assets ?????????????? ??????????????????
if os.path.isdir(ext_assets):
    n = 0
    for root, dirs, files in os.walk(ext_assets):
        for f in files:
            fp = os.path.join(root, f)
            arc = "assets/" + os.path.relpath(fp, ext_assets).replace("\\", "/")
            zout.write(fp, arc, zipfile.ZIP_DEFLATED)
            n += 1
    print("assets:", n)
# ???????????????? ????????????????????
if os.path.isdir(ext_jni):
    n = 0
    for abi in sorted(os.listdir(ext_jni)):
        adir = os.path.join(ext_jni, abi)
        if not os.path.isdir(adir): continue
        for f in sorted(os.listdir(adir)):
            if f.endswith(".so"):
                zout.write(os.path.join(adir, f), "lib/" + abi + "/" + f, zipfile.ZIP_DEFLATED)
                n += 1
    print("native libs:", n)
zout.close()
'@
$PyFile = Join-Path $Out "pack.py"
$PyCode | Out-File -FilePath $PyFile -Encoding ascii
$ExtAssets = Join-Path $Out "ext_assets"
$ExtJni = Join-Path $Out "ext_jni"
if (!(Test-Path $ExtAssets)) { New-Item -ItemType Directory $ExtAssets | Out-Null }
if (!(Test-Path $ExtJni)) { New-Item -ItemType Directory $ExtJni | Out-Null }
& python $PyFile "$Out\app.unsigned.apk" "$Out\app.packed.apk" "$Out\dex" $ExtAssets $ExtJni
if ($LASTEXITCODE -ne 0) { throw "pack failed" }

Write-Host "zipalign"
& "$Bt\zipalign.exe" -f 4 "$Out\app.packed.apk" "$Out\app.aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "6/6 sign"
$Ks = Join-Path $Project "npk.keystore"
if (!(Test-Path $Ks)) {
    & keytool -genkeypair -keystore $Ks -alias npk -keyalg RSA -keysize 2048 `
        -validity 10000 -storepass npkcalc -keypass npkcalc `
        -dname "CN=NPK Calculator"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}
$Apk = Join-Path $Project "NPKCalculator-1.28.apk"
if (Test-Path $Apk) { Remove-Item $Apk }
& "$Bt\apksigner.bat" sign --ks $Ks --ks-pass pass:npkcalc --key-pass pass:npkcalc --out $Apk "$Out\app.aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

& "$Bt\apksigner.bat" verify $Apk
Write-Host "DONE: $Apk"
