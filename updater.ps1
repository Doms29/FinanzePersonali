$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$Repo = 'Doms29/FinanzePersonali'
$Branch = 'main'
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$ManifestUrl = "https://raw.githubusercontent.com/$Repo/$Branch/version.json"
$LocalVersionFile = Join-Path $Root 'version.txt'
$AppFile = Join-Path $Root 'finanze_personali.py'
$LogFile = Join-Path $Root 'updater.log'

function Write-Log([string]$Message) {
    try { Add-Content -LiteralPath $LogFile -Value "$(Get-Date -Format s) $Message" -Encoding UTF8 } catch {}
}
function Start-Finanze {
    if (-not (Test-Path -LiteralPath $AppFile)) { Write-Log 'Applicazione non trovata.'; return }
    try {
        $pyLauncher = Get-Command 'py.exe' -ErrorAction SilentlyContinue
        if (-not $pyLauncher) { $pyLauncher = Get-Command 'py' -ErrorAction SilentlyContinue }
        if (-not $pyLauncher) { throw 'Python Launcher (py.exe) non trovato. Installa Python 3.' }
        $pythonExe = (& $pyLauncher.Source -3 -c 'import sys; print(sys.executable)' 2>$null | Select-Object -First 1).Trim()
        if (-not $pythonExe -or -not (Test-Path -LiteralPath $pythonExe)) { throw 'Python 3 non trovato.' }
        $pythonw = Join-Path (Split-Path -Parent $pythonExe) 'pythonw.exe'
        if (-not (Test-Path -LiteralPath $pythonw)) { throw 'pythonw.exe non trovato. Reinstalla Python 3 abilitando tcl/tk e il launcher.' }
        Start-Process -FilePath $pythonw -ArgumentList @('"' + $AppFile + '"') -WorkingDirectory $Root
        Write-Log 'Applicazione avviata.'
    } catch { Write-Log "ERRORE AVVIO: $($_.Exception.Message)" }
}

try {
    Write-Log 'Controllo aggiornamenti.'
    $manifest = Invoke-RestMethod -Uri $ManifestUrl -TimeoutSec 15 -Headers @{ 'Cache-Control'='no-cache' }
    $remoteVersion = [version]$manifest.version
    $localVersion = [version]'0.0.0'
    if (Test-Path -LiteralPath $LocalVersionFile) {
        try { $localVersion = [version](Get-Content -LiteralPath $LocalVersionFile -Raw).Trim() } catch {}
    }
    if ($remoteVersion -gt $localVersion) {
        Write-Log "Aggiornamento disponibile: $localVersion -> $remoteVersion"
        $stage = Join-Path ([System.IO.Path]::GetTempPath()) ('FinanzePersonali_' + [guid]::NewGuid().ToString('N'))
        New-Item -ItemType Directory -Path $stage | Out-Null
        $downloaded = @()
        foreach ($property in $manifest.files.PSObject.Properties) {
            $relative = [string]$property.Name
            if ($relative -match '(^|[\\/])\.\.([\\/]|$)' -or [System.IO.Path]::IsPathRooted($relative) -or $relative -eq 'finanze_personali.db') {
                throw "Percorso non consentito nel manifest: $relative"
            }
            $url = "https://raw.githubusercontent.com/$Repo/$Branch/$relative"
            $target = Join-Path $stage ($relative -replace '/', [System.IO.Path]::DirectorySeparatorChar)
            $parent = Split-Path -Parent $target
            New-Item -ItemType Directory -Force -Path $parent | Out-Null
            Invoke-WebRequest -Uri $url -OutFile $target -TimeoutSec 30 -UseBasicParsing
            $actual = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant()
            $expected = ([string]$property.Value.sha256).ToLowerInvariant()
            if ($actual -ne $expected) { throw "Verifica SHA256 fallita per $relative" }
            $downloaded += $relative
        }
        $backup = Join-Path $Root ('backup_update_' + (Get-Date -Format 'yyyyMMdd_HHmmss'))
        New-Item -ItemType Directory -Path $backup | Out-Null
        $applied = @()
        try {
            foreach ($relative in $downloaded) {
                $destination = Join-Path $Root ($relative -replace '/', [System.IO.Path]::DirectorySeparatorChar)
                $source = Join-Path $stage ($relative -replace '/', [System.IO.Path]::DirectorySeparatorChar)
                $destParent = Split-Path -Parent $destination
                New-Item -ItemType Directory -Force -Path $destParent | Out-Null
                if (Test-Path -LiteralPath $destination) {
                    $backupTarget = Join-Path $backup ($relative -replace '/', [System.IO.Path]::DirectorySeparatorChar)
                    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $backupTarget) | Out-Null
                    Copy-Item -LiteralPath $destination -Destination $backupTarget -Force
                }
                Copy-Item -LiteralPath $source -Destination $destination -Force
                $applied += $relative
            }
            Set-Content -LiteralPath $LocalVersionFile -Value ([string]$manifest.version) -Encoding ASCII
            Write-Log "Aggiornamento completato alla versione $remoteVersion. File: $($downloaded -join ', ')"
        } catch {
            Write-Log "ERRORE APPLICAZIONE UPDATE: $($_.Exception.Message). Ripristino backup."
            foreach ($relative in $applied) {
                $destination = Join-Path $Root ($relative -replace '/', [System.IO.Path]::DirectorySeparatorChar)
                $backupTarget = Join-Path $backup ($relative -replace '/', [System.IO.Path]::DirectorySeparatorChar)
                if (Test-Path -LiteralPath $backupTarget) { Copy-Item -LiteralPath $backupTarget -Destination $destination -Force }
            }
            throw
        }
        Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
    } else {
        Write-Log "Nessun aggiornamento. Versione locale $localVersion."
    }
} catch {
    Write-Log "Controllo/aggiornamento non riuscito: $($_.Exception.Message). Avvio la versione locale."
}
Start-Finanze
