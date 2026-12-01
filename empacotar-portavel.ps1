param(
    [string]$LibreOfficeHome = (Join-Path $env:ProgramFiles 'LibreOffice')
)

$ErrorActionPreference = 'Stop'

$office = (Resolve-Path -LiteralPath $LibreOfficeHome).Path
$officeExe = Join-Path $office 'program\soffice.exe'
if (-not (Test-Path -LiteralPath $officeExe -PathType Leaf)) {
    throw 'Indique a pasta do LibreOffice x64 com -LibreOfficeHome.'
}
$officeVersion = (Get-Item -LiteralPath $officeExe).VersionInfo.ProductVersion
$buildInfo = Get-Content -LiteralPath (Join-Path $office 'program\version.ini')
$buildId = ($buildInfo -match '^buildid=[0-9a-f]{40}$') -replace '^buildid=', ''

Push-Location -LiteralPath $PSScriptRoot
try {
    $jdk = if ($env:JAVA_HOME) {
        $env:JAVA_HOME
    } else {
        Split-Path -Parent (Split-Path -Parent (Get-Command jpackage.exe -ErrorAction Stop).Source)
    }
    $jpackage = Join-Path $jdk 'bin\jpackage.exe'
    if (-not (Test-Path -LiteralPath $jpackage)) {
        throw 'Aponte JAVA_HOME para o JDK 25 que sera usado no empacotamento.'
    }
    if (-not (Select-String -LiteralPath (Join-Path $jdk 'release') -SimpleMatch 'OS_ARCH="x86_64"' -Quiet)) {
        throw 'O pacote portatil precisa de um JDK para Windows x64.'
    }
    $env:JAVA_HOME = $jdk

    & .\mvnw.cmd -B -ntp package
    if ($LASTEXITCODE -ne 0) {
        throw 'O Maven nao conseguiu compilar ou validar o projeto.'
    }

    $target = (Resolve-Path -LiteralPath 'target').Path
    $work = Join-Path $target ('portable-' + [Guid]::NewGuid().ToString('N'))
    $inputJars = Join-Path $work 'input'
    $fxModules = Join-Path $inputJars 'javafx'
    New-Item -ItemType Directory -Path $fxModules -Force | Out-Null
    try {
        & .\mvnw.cmd -B -ntp dependency:copy-dependencies '-DincludeScope=runtime' "-DoutputDirectory=$inputJars"
        if ($LASTEXITCODE -ne 0) {
            throw 'O Maven nao conseguiu copiar as dependencias.'
        }

        $metadata = [xml](Get-Content -LiteralPath 'pom.xml' -Raw)
        $version = $metadata.project.version
        $mainJar = "doc-manager-$version.jar"
        Copy-Item -LiteralPath (Join-Path $target $mainJar) -Destination $inputJars
        $fxJars = @(Get-ChildItem -LiteralPath $inputJars -Filter 'javafx-*-win.jar' -File)
        if ($fxJars.Count -ne 3) {
            throw 'Os tres modulos JavaFX para Windows x64 sao necessarios.'
        }
        foreach ($fxJar in $fxJars) {
            Move-Item -LiteralPath $fxJar.FullName -Destination $fxModules
        }
        foreach ($fxStub in (Get-ChildItem -LiteralPath $inputJars -Filter 'javafx-*.jar' -File)) {
            Remove-Item -LiteralPath $fxStub.FullName
        }

        $images = Join-Path $work 'images'
        $packageArgs = @(
            '--type', 'app-image', '--dest', $images, '--name', 'DocManager', '--app-version', $version,
            '--description', 'Gerador de documentos Word a partir de planilhas Excel',
            '--input', $inputJars, '--main-jar', $mainJar,
            '--main-class', 'br.com.curbanisoftware.docmanager.Launcher',
            '--add-modules', 'java.desktop,java.logging,java.management,java.naming,java.sql,java.xml,jdk.charsets,jdk.crypto.ec,jdk.unsupported,jdk.zipfs',
            '--java-options', '--module-path=$APPDIR/javafx',
            '--java-options', '--add-modules=javafx.controls',
            '--java-options', '--enable-native-access=javafx.graphics',
            '--java-options', '-Ddocmanager.appdir=$APPDIR'
        )
        & $jpackage @packageArgs
        if ($LASTEXITCODE -ne 0) {
            throw 'O jpackage nao conseguiu criar a versao portatil.'
        }

        $image = Join-Path $images 'DocManager'
        $officeBundle = Join-Path $image 'libreoffice'
        Copy-Item -LiteralPath $office -Destination $officeBundle -Recurse
        $sourceNotice = @(
            "LibreOffice $officeVersion",
            'The original license and attribution files are included in this directory.',
            'LibreOffice source code is available under the licenses described in LICENSE.html.',
            "https://downloadarchive.documentfoundation.org/libreoffice/old/$officeVersion/src/"
        )
        if ($buildId) {
            $sourceNotice += "https://github.com/LibreOffice/core/tree/$buildId"
        }
        Set-Content -LiteralPath (Join-Path $officeBundle 'SOURCE.txt') -Value $sourceNotice -Encoding UTF8
        Copy-Item -LiteralPath 'README.md' -Destination $image

        $archive = Join-Path $work 'DocManager-Windows-x64.zip'
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [IO.Compression.ZipFile]::CreateFromDirectory($image, $archive, [IO.Compression.CompressionLevel]::Optimal, $true)
        $distribution = Join-Path $target 'DocManager-Windows-x64.zip'
        Move-Item -LiteralPath $archive -Destination $distribution -Force
        Write-Output "Pacote portatil criado em $distribution"
    } finally {
        if (Test-Path -LiteralPath $work) {
            $resolvedWork = (Resolve-Path -LiteralPath $work).Path
            if ($resolvedWork.StartsWith($target + '\portable-', [StringComparison]::OrdinalIgnoreCase) -and
                    (Split-Path -Parent $resolvedWork) -eq $target) {
                Remove-Item -LiteralPath $resolvedWork -Recurse -Force
            }
        }
    }
} finally {
    Pop-Location
}
