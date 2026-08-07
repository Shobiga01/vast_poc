# PowerShell script to simulate VAST requests (Amagi)
# Usage: .\scripts\load_test.ps1 -Count 500 -Concurrency 20

param (
    [string]$SspUrl = "http://localhost:8080/vast",
    [int]$Count = 500,
    [int]$Concurrency = 5
)

$Genres = @("Sports", "News", "Comedy", "Drama", "Kids")
$Devices = @("Roku", "Samsung", "Apple", "Amazon")
$Publishers = @("pub-001", "pub-002", "pub-003", "pub-004", "pub-005", "pub-006", "pub-007", "pub-008", "pub-009", "pub-010")
$AppBundles = @("com.streamflix.app", "com.sportshub.ctv", "com.newsnow.app", "com.kidszone.app", "com.musicwave.app", "com.livegametv.app", "com.homecooktv.app", "com.travelreel.app", "com.fitstream.app", "com.docuverse.app")

Write-Host "Firing $Count requests at $SspUrl with concurrency $Concurrency..."

# We run requests asynchronously using Jobs/Runspaces or standard task loops in PowerShell
for ($i = 1; $i -le $Count; $i += $Concurrency) {
    $jobs = @()
    for ($j = 0; $j -lt $Concurrency; $j++) {
        $idx = $i + $j
        if ($idx -gt $Count) { break }
        
        $genre = $Genres[(Get-Random -Minimum 0 -Maximum $Genres.Length)]
        $device = $Devices[(Get-Random -Minimum 0 -Maximum $Devices.Length)]
        $pubIdx = (Get-Random -Minimum 0 -Maximum $Publishers.Length)
        $publisher = $Publishers[$pubIdx]
        $bundle = $AppBundles[$pubIdx]
        $slots = (Get-Random -Minimum 1 -Maximum 4)
        $requestId = "req-$((Get-Random -Minimum 1000 -Maximum 9999))-$((Get-Random -Minimum 1000 -Maximum 9999))"
        $url = "${SspUrl}?w=1920&h=1080&pod_max_dur=60&pod_ad_slots=${slots}&content_id=${requestId}&content_genre=${genre}&device_make=${device}&publisher_id=${publisher}&app_bundle=${bundle}"
        
        $jobs += Start-Job -ScriptBlock {
            param($targetUrl)
            try {
                $response = Invoke-WebRequest -Uri $targetUrl -UseBasicParsing -TimeoutSec 10
            } catch {}
        } -ArgumentList $url
    }
    
    # Wait for the jobs to complete
    $jobs | Wait-Job | Remove-Job
    Write-Host "Processed batch up to request #$idx"
}

