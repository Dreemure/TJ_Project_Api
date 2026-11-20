#Requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [string]$Context,
    [Parameter(Mandatory)]
    [ValidateNotNullOrEmpty()]
    [string[]]$Images,
    [string]$NodeContainer = 'desktop-control-plane'
)

$ErrorActionPreference = 'Stop'

function Invoke-ImageTool {
    param([string]$Tool)
    & $Tool @args
    if ($LASTEXITCODE -ne 0) { throw "$Tool $($args -join ' ') failed (exit $LASTEXITCODE)." }
}

switch -Wildcard ($Context) {
    'kind-*' {
        $clusterName = $Context.Substring(5)
        $dockerApi = [version](Invoke-ImageTool docker version --format '{{.Server.APIVersion}}')
        if ($dockerApi -lt [version]'1.48') {
            Invoke-ImageTool kind load docker-image --name $clusterName @Images
            break
        }

        # Docker's containerd store can keep a multi-platform index with only the host's layers.
        # Export that platform so kind can import the complete archive.
        $platform = Invoke-ImageTool docker version --format '{{.Server.Os}}/{{.Server.Arch}}'
        $archive = Join-Path ([System.IO.Path]::GetTempPath()) "tj-kind-images-$([guid]::NewGuid()).tar"
        Write-Host "==> Loading $($Images.Count) $platform images into kind cluster '$clusterName'"
        try {
            Invoke-ImageTool docker image save --platform $platform --output $archive @Images
            Invoke-ImageTool kind load image-archive --name $clusterName $archive
        }
        finally {
            Remove-Item -LiteralPath $archive -Force -ErrorAction SilentlyContinue
        }
    }
    'docker-desktop' {
        $desktopNode = & docker container inspect $NodeContainer --format '{{.State.Running}}' 2>$null
        if ($LASTEXITCODE -ne 0 -or $desktopNode -ne 'true') {
            throw "Docker Desktop kind node '$NodeContainer' is unavailable. For a shared image store use -ImageSource Preloaded."
        }
        $archive = Join-Path ([System.IO.Path]::GetTempPath()) "tj-images-$([guid]::NewGuid()).tar"
        $nodeArchive = "/tmp/tj-images-$([guid]::NewGuid()).tar"
        try {
            Invoke-ImageTool docker save --output $archive @Images
            Invoke-ImageTool docker cp $archive "${NodeContainer}:$nodeArchive"
            Invoke-ImageTool docker exec $NodeContainer ctr -n k8s.io images import $nodeArchive
        }
        finally {
            Remove-Item -LiteralPath $archive -Force -ErrorAction SilentlyContinue
            & docker exec $NodeContainer rm -f $nodeArchive | Out-Null
        }
    }
    default {
        if (-not (Get-Command minikube -ErrorAction SilentlyContinue)) {
            throw "Unsupported local context '$Context'. Use -ImageSource Registry or load the images and use -ImageSource Preloaded."
        }
        foreach ($image in $Images) {
            Invoke-ImageTool minikube -p $Context image load --daemon --overwrite=true $image
        }
    }
}
