# Downloads three.js r160 (MIT) and the two example models the dance renderer uses into dl\.
# Only needed to re-render the party-mode dancers; the rendered frames are already in assets\dancers.
#   Samba Dancing.fbx  - three.js examples (from Adobe Mixamo; not redistributed in this repo)
#   RobotExpressive.glb - three.js examples, by Tomas Laulhe (CC0)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$base = 'https://raw.githubusercontent.com/mrdoob/three.js/r160/'
$dl = Join-Path $PSScriptRoot 'dl'
$files = [ordered]@{
    'build/three.module.js'                                   = 'three.module.js'
    'examples/jsm/loaders/FBXLoader.js'                       = 'jsm/loaders/FBXLoader.js'
    'examples/jsm/loaders/GLTFLoader.js'                      = 'jsm/loaders/GLTFLoader.js'
    'examples/jsm/libs/fflate.module.js'                      = 'jsm/libs/fflate.module.js'
    'examples/jsm/curves/NURBSCurve.js'                       = 'jsm/curves/NURBSCurve.js'
    'examples/jsm/curves/NURBSUtils.js'                       = 'jsm/curves/NURBSUtils.js'
    'examples/jsm/utils/BufferGeometryUtils.js'               = 'jsm/utils/BufferGeometryUtils.js'
    'examples/models/fbx/Samba%20Dancing.fbx'                 = 'models/samba.fbx'
    'examples/models/gltf/RobotExpressive/RobotExpressive.glb' = 'models/robot.glb'
}
foreach ($k in $files.Keys) {
    $to = Join-Path $dl $files[$k]
    if (Test-Path $to) { continue }
    New-Item -ItemType Directory -Force (Split-Path $to) | Out-Null
    Write-Host "get $k"
    Invoke-WebRequest -UseBasicParsing ($base + $k) -OutFile $to
}
Write-Host 'Done.'
