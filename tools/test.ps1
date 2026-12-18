# Run pure-JVM unit tests (avoids Gradle Test Executor @argfile encoding issues on non-ASCII Windows paths).
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'build.ps1') compileDebugUnitTestKotlin
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$caches = Join-Path $root '.gradle\caches\modules-2\files-2.1'
$junit = (Get-ChildItem (Join-Path $caches 'junit\junit\4.13.2') -Recurse -Filter 'junit-4.13.2.jar' | Select-Object -First 1).FullName
$hamcrest = (Get-ChildItem (Join-Path $caches 'org.hamcrest\hamcrest-core') -Recurse -Filter '*.jar' | Select-Object -First 1).FullName
$orgjson = (Get-ChildItem (Join-Path $caches 'org.json\json\20240303') -Recurse -Filter 'json-20240303.jar' | Select-Object -First 1).FullName
$ktstd = (Get-ChildItem (Join-Path $caches 'org.jetbrains.kotlin\kotlin-stdlib\2.0.21') -Recurse -Filter 'kotlin-stdlib-2.0.21.jar' | Select-Object -First 1).FullName

$mainCls = Join-Path $root 'app\app\build\tmp\kotlin-classes\debug'
$testCls = Join-Path $root 'app\app\build\tmp\kotlin-classes\debugUnitTest'
$testClasses = Get-ChildItem -Path $testCls -Recurse -Filter '*Test.class' |
    Where-Object { $_.Name -notlike '*$*' } |
    ForEach-Object {
        $rel = $_.FullName.Substring($testCls.Length + 1)
        ($rel -replace '\.class$', '') -replace '[\\/]', '.'
    } | Sort-Object

if (-not $testClasses -or $testClasses.Count -eq 0) {
    Write-Error "No *Test.class files found in $testCls"
    exit 1
}

$cp = "$mainCls;$testCls;$junit;$hamcrest;$orgjson;$ktstd"
$java = Join-Path $root 'toolchain\jdk17\bin\java.exe'

& $java "-Dfile.encoding=UTF-8" -cp $cp org.junit.runner.JUnitCore @testClasses
exit $LASTEXITCODE
