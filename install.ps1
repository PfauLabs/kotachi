# Standalone Windows installer for kotachi (https://github.com/PfauLabs/kotachi).
# Installs the platform-independent kotachi CLI bundle (requires JDK 17 or newer).
#
# Usage:
#   irm https://github.com/PfauLabs/kotachi/releases/latest/download/install.ps1 | iex
#   $env:KOTACHI_VERSION = "0.10.1"; irm https://github.com/PfauLabs/kotachi/releases/latest/download/install.ps1 | iex
#
# Environment:
#   KOTACHI_VERSION         version to install, with or without leading v (default: latest release)
#   KOTACHI_HOME            install directory (default: %LOCALAPPDATA%\kotachi); must be empty,
#                           missing, or an earlier kotachi install
#   KOTACHI_RELEASES_URL    release base URL (default: https://github.com/PfauLabs/kotachi/releases)
#   KOTACHI_JAVA_HOME       JDK 17+ used to verify and run kotachi (falls back to JAVA_HOME / PATH)
#   KOTACHI_NO_MODIFY_PATH  set to 1 to skip updating the user PATH environment variable

$ErrorActionPreference = "Stop"

try {
    [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
} catch {
    # PowerShell 7+ manages TLS automatically.
}

$ReleasesUrl = if ($env:KOTACHI_RELEASES_URL) { $env:KOTACHI_RELEASES_URL.TrimEnd("/") } else { "https://github.com/PfauLabs/kotachi/releases" }
$InstallRoot = if ($env:KOTACHI_HOME) { $env:KOTACHI_HOME } else { Join-Path $env:LOCALAPPDATA "kotachi" }
$Marker = ".kotachi-install"

function Fail([string]$Message) {
    throw "kotachi-install: $Message"
}

function Assert-Java17 {
    $javaCmd = $null
    if ($env:KOTACHI_JAVA_HOME) {
        $javaCmd = Join-Path $env:KOTACHI_JAVA_HOME "bin\java.exe"
    } elseif ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME "bin\java.exe") -PathType Leaf)) {
        $javaCmd = Join-Path $env:JAVA_HOME "bin\java.exe"
    } else {
        $found = Get-Command java.exe -ErrorAction SilentlyContinue
        if ($found) { $javaCmd = $found.Source }
    }

    if (-not $javaCmd -or -not (Test-Path -LiteralPath $javaCmd -PathType Leaf)) {
        Fail "no Java runtime found; kotachi needs JDK 17 or newer (set JAVA_HOME, or KOTACHI_JAVA_HOME)"
    }

    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $props = (& $javaCmd -XshowSettings:properties -version 2>&1 | Out-String)
    } finally {
        $ErrorActionPreference = $prevEap
    }

    if ($props -notmatch '(?m)^\s*java\.specification\.version\s*=\s*(\S+)') {
        Fail "cannot tell the version of $javaCmd; kotachi needs JDK 17 or newer"
    }
    $spec = $Matches[1].Trim()
    $majorStr = $spec -replace '^1\.', ''
    $majorStr = ($majorStr -split '\.')[0]
    $major = 0
    if (-not [int]::TryParse($majorStr, [ref]$major)) {
        Fail "cannot tell the version of $javaCmd; kotachi needs JDK 17 or newer"
    }
    if ($major -lt 17) {
        Fail "$javaCmd is Java $spec; kotachi needs JDK 17 or newer (set JAVA_HOME, or KOTACHI_JAVA_HOME)"
    }
}

function Resolve-Version {
    if ($env:KOTACHI_VERSION) {
        $v = $env:KOTACHI_VERSION.Trim().TrimStart("v")
        if (-not $v -or $v -notmatch '^[0-9A-Za-z.-]+$') {
            Fail "'$v' is not a valid version"
        }
        return $v
    }

    $latestUrl = "$ReleasesUrl/latest"
    $location = ""
    try {
        $req = [System.Net.HttpWebRequest]::Create($latestUrl)
        $req.AllowAutoRedirect = $false
        $req.Method = "GET"
        $req.UserAgent = "kotachi-installer"
        $resp = $req.GetResponse()
        try {
            $location = $resp.Headers["Location"]
        } finally {
            $resp.Close()
        }
    } catch [System.Net.WebException] {
        if ($_.Exception.Response) {
            $location = $_.Exception.Response.Headers["Location"]
            $_.Exception.Response.Close()
        }
    }

    if (-not $location -or $location -notmatch '/tag/v?([^/\s]+)$') {
        Fail "could not resolve the latest release from $latestUrl (got '$location'); set `$env:KOTACHI_VERSION = 'X.Y.Z'"
    }
    $v = $Matches[1]
    if (-not $v -or $v -notmatch '^[0-9A-Za-z.-]+$') {
        Fail "'$v' is not a valid version"
    }
    return $v
}

function Test-InstallRootSafe([string]$Root) {
    if (-not (Test-Path -LiteralPath $Root)) {
        return
    }
    $item = Get-Item -LiteralPath $Root -Force
    if (-not $item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        Fail "refusing to replace ${Root}: it is not a directory. Set KOTACHI_HOME to a dedicated directory."
    }
    if (Test-Path -LiteralPath (Join-Path $Root $Marker) -PathType Leaf) {
        return
    }
    $hasLayout = (Test-Path -LiteralPath (Join-Path $Root "bin\kotachi.bat") -PathType Leaf) -and
                 (Test-Path -LiteralPath (Join-Path $Root "lib\kotachi-classpath.jar") -PathType Leaf)
    if ($hasLayout) {
        return
    }
    $entries = @(Get-ChildItem -LiteralPath $Root -Force)
    if ($entries.Count -eq 0) {
        return
    }
    Fail "refusing to replace ${Root}: it is not empty and holds no kotachi install ($Marker is missing). Set KOTACHI_HOME to an empty or dedicated directory."
}

function Download-File([string]$Url, [string]$OutFile) {
    $prevProgress = $ProgressPreference
    $ProgressPreference = "SilentlyContinue"
    try {
        Invoke-WebRequest -Uri $Url -OutFile $OutFile -UseBasicParsing
    } finally {
        $ProgressPreference = $prevProgress
    }
}

function Verify-Sha256([string]$ArchivePath, [string]$SumsPath, [string]$ArchiveName) {
    $expected = $null
    foreach ($line in @(Get-Content -LiteralPath $SumsPath)) {
        $trimmed = $line.Trim()
        if (-not $trimmed) { continue }
        $parts = @($trimmed -split '\s+', 2)
        if ($parts.Count -eq 2) {
            $file = $parts[1].TrimStart("*")
            if ($file -eq $ArchiveName) {
                $expected = $parts[0].ToLowerInvariant()
                break
            }
        }
    }
    if (-not $expected) {
        Fail "SHA256SUMS.txt does not list $ArchiveName"
    }
    $actual = (Get-FileHash -LiteralPath $ArchivePath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($expected -ne $actual) {
        Fail "checksum mismatch for ${ArchiveName}: expected $expected, got $actual"
    }
}

# [Environment] would read the PATH with its variables filled in and write it back like that, so
# that %JAVA_HOME%\bin no longer follows JAVA_HOME. The registry has the entries as they are.
function Add-ToUserPath([string]$Dir) {
    if ($env:KOTACHI_NO_MODIFY_PATH -eq "1") {
        return $false
    }
    $normDir = $Dir.TrimEnd("\")
    $key = [Microsoft.Win32.Registry]::CurrentUser.CreateSubKey("Environment")
    try {
        $kind = [Microsoft.Win32.RegistryValueKind]::ExpandString
        if ($key.GetValueNames() -contains "Path") { $kind = $key.GetValueKind("Path") }
        $userPath = [string]$key.GetValue("Path", "", [Microsoft.Win32.RegistryValueOptions]::DoNotExpandEnvironmentNames)
        $exists = $false
        foreach ($p in ([Environment]::ExpandEnvironmentVariables($userPath) -split ';')) {
            if ($p.Trim().TrimEnd("\").Equals($normDir, [StringComparison]::OrdinalIgnoreCase)) {
                $exists = $true
                break
            }
        }
        if (-not $exists) {
            $parts = @($userPath -split ';' | Where-Object { $_.Trim() -ne "" })
            $key.SetValue("Path", (($parts + $Dir) -join ';'), $kind)
        }
    } finally {
        $key.Close()
    }
    if (-not $exists) {
        # Programs hear about a change from [Environment] alone, so make one: delete a variable
        # that does not exist. A plain $null would arrive as an empty string.
        [Environment]::SetEnvironmentVariable("KOTACHI_PATH_CHANGED", [NullString]::Value, "User")
    }

    $procParts = @($env:Path -split ';' | Where-Object { $_ -and $_.Trim() -ne "" })
    $inProc = $false
    foreach ($p in $procParts) {
        if ($p.Trim().TrimEnd("\").Equals($normDir, [StringComparison]::OrdinalIgnoreCase)) {
            $inProc = $true
            break
        }
    }
    if (-not $inProc) {
        $env:Path = "$Dir;$env:Path"
    }
    return (-not $exists)
}

function Main {
    Assert-Java17

    $version = Resolve-Version
    $tag = "v$version"
    $bundle = "kotachi-$version"
    $archive = "$bundle.zip"
    $baseUrl = "$ReleasesUrl/download/$tag"

    Test-InstallRootSafe -Root $InstallRoot

    $tmpDir = Join-Path ([IO.Path]::GetTempPath()) ("kotachi-install-" + [Guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Path $tmpDir -Force | Out-Null
    $stageDir = $null

    try {
        $zipPath = Join-Path $tmpDir $archive
        $sumsPath = Join-Path $tmpDir "SHA256SUMS.txt"

        Write-Host "Installing kotachi $version..."
        try {
            Download-File -Url "$baseUrl/$archive" -OutFile $zipPath
        } catch {
            Fail "cannot download $baseUrl/$archive"
        }
        try {
            Download-File -Url "$baseUrl/SHA256SUMS.txt" -OutFile $sumsPath
        } catch {
            Fail "cannot download $baseUrl/SHA256SUMS.txt"
        }

        Verify-Sha256 -ArchivePath $zipPath -SumsPath $sumsPath -ArchiveName $archive

        $parent = Split-Path -Parent $InstallRoot
        if ($parent -and -not (Test-Path -LiteralPath $parent)) {
            New-Item -ItemType Directory -Path $parent -Force | Out-Null
        }

        $stageParent = if ($parent) { $parent } else { $tmpDir }
        $stageDir = Join-Path $stageParent (".kotachi-stage-" + [Guid]::NewGuid().ToString("N"))
        Expand-Archive -LiteralPath $zipPath -DestinationPath $stageDir -Force

        $bundleDir = Join-Path $stageDir $bundle
        if (-not (Test-Path -LiteralPath (Join-Path $bundleDir "bin\kotachi.bat") -PathType Leaf)) {
            Fail "archive $archive does not contain $bundle\bin\kotachi.bat"
        }
        Set-Content -LiteralPath (Join-Path $bundleDir $Marker) -Value $tag -Encoding ASCII

        $backupDir = $null
        if (Test-Path -LiteralPath $InstallRoot) {
            $backupDir = Join-Path $stageParent (".kotachi-old-" + [Guid]::NewGuid().ToString("N"))
            Move-Item -LiteralPath $InstallRoot -Destination $backupDir
        }
        try {
            Move-Item -LiteralPath $bundleDir -Destination $InstallRoot
        } catch {
            if ($backupDir -and (Test-Path -LiteralPath $backupDir)) {
                Move-Item -LiteralPath $backupDir -Destination $InstallRoot -ErrorAction SilentlyContinue
            }
            throw
        }
        if ($backupDir -and (Test-Path -LiteralPath $backupDir)) {
            Remove-Item -LiteralPath $backupDir -Recurse -Force -ErrorAction SilentlyContinue
        }

        $binDir = Join-Path $InstallRoot "bin"
        $kotachiBat = Join-Path $binDir "kotachi.bat"
        $installed = (& $kotachiBat --version | Out-String).Trim()
        if ($LASTEXITCODE -ne 0) {
            Fail "the installed kotachi does not run: $kotachiBat --version failed"
        }

        $addedPath = Add-ToUserPath -Dir $binDir
        Write-Host "Installed $installed at $kotachiBat"
        if ($addedPath) {
            Write-Host "Added $binDir to your user PATH. Open a new terminal if another shell does not see kotachi yet."
        }
    } finally {
        if ($stageDir -and (Test-Path -LiteralPath $stageDir)) {
            Remove-Item -LiteralPath $stageDir -Recurse -Force -ErrorAction SilentlyContinue
        }
        Remove-Item -LiteralPath $tmpDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}

Main
