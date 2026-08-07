# PowerShell script to simulate full player lifecycle requests (mock-player)
# Usage: .\scripts\load_test_full.ps1 -Count 10 -Concurrency 2 -Speed 50

param (
    [string]$SspUrl = "http://localhost:8080",
    [int]$Count = 10,
    [int]$Concurrency = 2,
    [int]$Speed = 50
)

$Genres = @("Sports", "News", "Comedy", "Drama", "Kids")
$Publishers = @("pub-001", "pub-002", "pub-003", "pub-004", "pub-005", "pub-006", "pub-007", "pub-008", "pub-009", "pub-010")
$AppBundles = @("com.streamflix.app", "com.sportshub.ctv", "com.newsnow.app", "com.kidszone.app", "com.musicwave.app", "com.livegametv.app", "com.homecooktv.app", "com.travelreel.app", "com.fitstream.app", "com.docuverse.app")

Write-Host "Firing $Count full-lifecycle requests via mock-player (concurrency $Concurrency, speed ${Speed}x)..."

for ($i = 1; $i -le $Count; $i += $Concurrency) {
    $jobs = @()
    for ($j = 0; $j -lt $Concurrency; $j++) {
        $idx = $i + $j
        if ($idx -gt $Count) { break }
        
        $genre = $Genres[(Get-Random -Minimum 0 -Maximum $Genres.Length)]
        $pubIdx = (Get-Random -Minimum 0 -Maximum $Publishers.Length)
        $publisher = $Publishers[$pubIdx]
        $bundle = $AppBundles[$pubIdx]
        $slots = (Get-Random -Minimum 1 -Maximum 4)
        $requestId = "req-$((Get-Random -Minimum 1000 -Maximum 9999))-$((Get-Random -Minimum 1000 -Maximum 9999))"
        
        $argsList = "-pl", "mock-player", "exec:java", "-Dexec.args=--ssp $SspUrl --speed $Speed --param pod_max_dur=60 --param pod_ad_slots=$slots --param content_genre=$genre --param content_id=$requestId --param publisher_id=$publisher --param app_bundle=$bundle"
        
        $jobs += Start-Job -ScriptBlock {
            param($aList)
            # Run mvn in a job
            & mvn -q @aList
        } -ArgumentList (,$argsList)
    }
    
    # Wait for the batch of player processes to complete
    $jobs | Wait-Job | Remove-Job
    Write-Host "Processed batch up to request #$idx"
}

Write-Host "Done! tracking-events should now have impression/start/quartile/complete rows in ClickHouse."
