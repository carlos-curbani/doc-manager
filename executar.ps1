& {
    $ErrorActionPreference = 'Stop'
    $ProgressPreference = 'SilentlyContinue'

    $versao = '0.4.1'
    $pacote = 'DocManager-Windows-x64.zip'
    $sha256 = 'DCFAAF5B5556258F87DB5C3C54615C1933B57484F76E036BB099B0DCDEEA7EBC'
    $url = "https://github.com/carloscurbani-prog/doc-manager/releases/download/v$versao/$pacote"

    $raiz = [IO.Directory]::CreateDirectory((Join-Path $env:LOCALAPPDATA 'DocManager')).FullName
    $destino = Join-Path $raiz $versao
    $executavel = Join-Path $destino 'DocManager\DocManager.exe'

    if (-not (Test-Path -LiteralPath $executavel -PathType Leaf)) {
        $trabalho = [IO.Directory]::CreateDirectory(
            (Join-Path $raiz ('preparando-' + [Guid]::NewGuid().ToString('N')))
        ).FullName
        try {
            $zip = Join-Path $trabalho $pacote
            Write-Host "Baixando Doc Manager $versao..."
            Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $zip
            if ((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash -ne $sha256) {
                throw 'O SHA-256 do ZIP recebido difere do valor publicado.'
            }

            Write-Host 'Extraindo a versão portátil...'
            Add-Type -AssemblyName System.IO.Compression.FileSystem
            $extraido = Join-Path $trabalho 'extraido'
            [IO.Compression.ZipFile]::ExtractToDirectory($zip, $extraido)
            $origem = (Resolve-Path -LiteralPath $extraido).Path
            if ((Split-Path -Parent $origem) -ne $trabalho -or (Split-Path -Parent $destino) -ne $raiz) {
                throw 'O caminho de extração está fora da pasta do Doc Manager.'
            }
            if (-not (Test-Path -LiteralPath (Join-Path $origem 'DocManager\DocManager.exe') -PathType Leaf)) {
                throw 'O ZIP recebido não contém DocManager.exe.'
            }
            try {
                [IO.Directory]::Move($origem, $destino)
            } catch [IO.IOException] {
                if (-not (Test-Path -LiteralPath $executavel -PathType Leaf)) {
                    throw
                }
            }
        } finally {
            $temporario = (Resolve-Path -LiteralPath $trabalho).Path
            if ((Split-Path -Parent $temporario) -eq $raiz -and (Split-Path -Leaf $temporario) -like 'preparando-*') {
                Remove-Item -LiteralPath $temporario -Recurse -Force -ErrorAction Continue
            }
        }
    }

    Start-Process -FilePath $executavel -WorkingDirectory (Split-Path -Parent $executavel)
}
