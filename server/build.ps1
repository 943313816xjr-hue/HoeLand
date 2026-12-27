# Windows PowerShell / PowerShell 7, JDK 17+
$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Force -Path build | Out-Null
    $api = "build/spigot-1.13.2-shaded.jar"
    if (-not (Test-Path $api)) {
        Invoke-WebRequest -UseBasicParsing -Uri "https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/spigot-api/1.13.2-R0.1-SNAPSHOT/spigot-api-1.13.2-R0.1-20190423.030901-214-shaded.jar" -OutFile $api
    }
    if ((Get-FileHash -Algorithm SHA256 -Path $api).Hash -ne "7f16405652a4d8adbdb3aac0ec39e5daa637312a9391b4137fe4db603d946274") {
        throw "Unexpected Spigot API checksum."
    }
    foreach ($folder in @("build/classes", "build/test")) {
        if (Test-Path $folder) { Remove-Item -Recurse -Force $folder }
        New-Item -ItemType Directory $folder | Out-Null
    }
    $sources = (Get-ChildItem -Path src/main/java/dev/hoeland/*.java).FullName
    javac --release 8 "-Xlint:-options" -encoding UTF-8 -cp $api -d build/classes $sources
    if ($LASTEXITCODE -ne 0) { throw "Plugin compilation failed." }
    Copy-Item src/main/resources/*.yml build/classes/
    $plugin = "build/HoeLand-2.0.0-beta.6.jar"
    jar cf $plugin -C build/classes .
    if ($LASTEXITCODE -ne 0) { throw "Packaging failed." }
    javac --release 8 "-Xlint:-options" -encoding UTF-8 -cp "$api;$plugin" -d build/test src/test/java/dev/hoeland/Checks.java src/test/java/dev/hoeland/InventorySmoke.java
    if ($LASTEXITCODE -ne 0) { throw "Test compilation failed." }
    java -cp "$api;$plugin;build/test" dev.hoeland.Checks events
    if ($LASTEXITCODE -ne 0) { throw "Tests failed." }
    java -cp "$api;$plugin;build/test" dev.hoeland.InventorySmoke
    if ($LASTEXITCODE -ne 0) { throw "Inventory smoke test failed." }
    Write-Output $plugin
} finally {
    Pop-Location
}
