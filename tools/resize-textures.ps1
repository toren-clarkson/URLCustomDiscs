param([Parameter(Mandatory=$true)][string]$AtlasPath)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$projectRoot=Split-Path $PSScriptRoot -Parent
$stream=New-Object IO.MemoryStream(,[IO.File]::ReadAllBytes((Resolve-Path -LiteralPath $AtlasPath)))
$atlas=[Drawing.Image]::FromStream($stream)
function Save-Pixels($image,$rect,$destination){
    $output=New-Object Drawing.Bitmap(16,16)
    $graphics=[Drawing.Graphics]::FromImage($output)
    $graphics.InterpolationMode=[Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
    $graphics.PixelOffsetMode=[Drawing.Drawing2D.PixelOffsetMode]::Half
    $graphics.CompositingMode=[Drawing.Drawing2D.CompositingMode]::SourceCopy
    $graphics.DrawImage($image,(New-Object Drawing.Rectangle(0,0,16,16)),$rect,[Drawing.GraphicsUnit]::Pixel)
    $graphics.Dispose();$output.Save($destination,[Drawing.Imaging.ImageFormat]::Png);$output.Dispose()
}
try {
    $halfWidth=$atlas.Width/2;$halfHeight=$atlas.Height/2
    foreach($face in @(@('front',0,0),@('side',1,0),@('top',0,1),@('back',1,1))){
        $rect=New-Object Drawing.Rectangle(($face[1]*$halfWidth),($face[2]*$halfHeight),$halfWidth,$halfHeight)
        Save-Pixels $atlas $rect (Join-Path $projectRoot "resourcepack/assets/discworkshop/textures/block/disc_burner_$($face[0]).png")
    }
} finally {$atlas.Dispose();$stream.Dispose()}
foreach($name in @('empty_disc','recorded_disc')){
    $target=Join-Path $projectRoot "resourcepack/assets/discworkshop/textures/item/$name.png"
    $image=[Drawing.Image]::FromStream((New-Object IO.MemoryStream(,[IO.File]::ReadAllBytes($target))))
    try {Save-Pixels $image (New-Object Drawing.Rectangle(0,0,$image.Width,$image.Height)) $target} finally {$image.Dispose()}
}
Write-Output 'All six pack textures saved at exactly 16x16 pixels.'
