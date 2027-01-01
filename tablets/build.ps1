param(
    [Parameter(Mandatory=$true)][string]$AndroidJar,
    [Parameter(Mandatory=$true)][string]$BuildTools,
    [Parameter(Mandatory=$true)][string]$Jdk,
    [Parameter(Mandatory=$true)][string]$Jsoup,
    [Parameter(Mandatory=$true)][string]$SigningKey,
    [string]$Output = 'ZenoPlay-Tab.apk'
)
$ErrorActionPreference = 'Stop'
$AndroidJar = (Resolve-Path $AndroidJar).Path
$BuildTools = (Resolve-Path $BuildTools).Path
$env:JAVA_HOME = (Resolve-Path $Jdk).Path
$Jsoup = (Resolve-Path $Jsoup).Path
$SigningKey = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($SigningKey)
$Output = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Output)
$env:Path = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:Path
$project = $PSScriptRoot
$build = Join-Path $project 'build'
$deps = Join-Path $build 'dependencies'
New-Item -ItemType Directory -Force $deps | Out-Null
foreach ($dep in @(
    @{ Name='webkit'; Version='1.12.1' },
    @{ Name='core'; Version='1.1.0' }
)) {
    $name = $dep.Name
    $version = $dep.Version
    $folder = Join-Path $deps $name
    $aar = Join-Path $folder "$name-$version.aar"
    New-Item -ItemType Directory -Force $folder | Out-Null
    if (!(Test-Path "$folder/classes.jar")) {
        Invoke-WebRequest "https://dl.google.com/dl/android/maven2/androidx/$name/$name/$version/$name-$version.aar" -OutFile $aar
        Push-Location $folder
        try {
            & "$env:JAVA_HOME/bin/jar.exe" xf $aar classes.jar
            if ($LASTEXITCODE -ne 0) { throw "Could not extract $name" }
        } finally { Pop-Location }
    }
}
$webkit = "$deps/webkit/classes.jar"
$core = "$deps/core/classes.jar"
New-Item -ItemType Directory -Force "$build/classes","$build/generated","$build/dex" | Out-Null

function Run([string]$exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "$exe failed with code $LASTEXITCODE" }
}

Run "$BuildTools/aapt2.exe" @('compile','--dir',"$project/res",'-o',"$build/resources.zip")
Run "$BuildTools/aapt2.exe" @('link','-I',$AndroidJar,'--manifest',"$project/AndroidManifest.xml",
    '--java',"$build/generated",'-o',"$build/resources.apk","$build/resources.zip")
$sources = Get-ChildItem "$project/src","$build/generated" -Filter '*.java' -Recurse | ForEach-Object FullName
Run "$env:JAVA_HOME/bin/javac.exe" (@('-encoding','UTF-8','--release','8','-cp',
    "$AndroidJar;$Jsoup;$webkit;$core",'-d',"$build/classes") + $sources)
Run "$env:JAVA_HOME/bin/jar.exe" @('cf',"$build/app.jar",'-C',"$build/classes",'.')
Run "$BuildTools/d8.bat" @('--min-api','23','--lib',$AndroidJar,'--output',"$build/dex","$build/app.jar",$Jsoup,$webkit,$core)
Copy-Item "$build/resources.apk" "$build/unsigned.apk" -Force
Push-Location "$build/dex"
try {
    $dex = Get-ChildItem -Filter 'classes*.dex' | ForEach-Object Name
    Run "$BuildTools/aapt.exe" (@('add',"$build/unsigned.apk") + $dex)
} finally { Pop-Location }
Run "$BuildTools/zipalign.exe" @('-f','4',"$build/unsigned.apk","$build/aligned.apk")
if (!$env:ZENOPLAY_TAB_PASSWORD) { throw 'Set ZENOPLAY_TAB_PASSWORD before signing' }
if (!(Test-Path -LiteralPath $SigningKey)) {
    Run "$env:JAVA_HOME/bin/keytool.exe" @('-genkeypair','-keystore',$SigningKey,'-storepass:env','ZENOPLAY_TAB_PASSWORD',
        '-keypass:env','ZENOPLAY_TAB_PASSWORD','-alias','tab','-keyalg','RSA','-keysize','2048',
        '-validity','10000','-dname','CN=ZenoPlay Tab Sideload')
}
Run "$BuildTools/apksigner.bat" @('sign','--ks',$SigningKey,'--ks-pass','env:ZENOPLAY_TAB_PASSWORD','--key-pass','env:ZENOPLAY_TAB_PASSWORD',
     '--v4-signing-enabled','false','--out',$Output,"$build/aligned.apk")
Run "$BuildTools/apksigner.bat" @('verify','--verbose',$Output)
