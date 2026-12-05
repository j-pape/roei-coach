// Clips van de meetlat voor het schuiven van de landmarks (gedeeld door landmark-drift.mjs en review-gt.mjs).
// exp = export met de gladgestreken landmarks (en bootmetingen), gt = ground truth, video = bestand in ../testdata/ (via manifest.json).
export const DRIFT_CLIPS = [
  { id: 'J03', label: 'J03 (4x, slag)', exp: 'out/hull1e4c/json/J03-roi.roei.json', gt: 'groundtruth/J03.json', pixels: 'out/tap/J03-pixels.json', manifestId: 'J03' },
  { id: 'J06', label: 'J06 (2x, slag)', exp: 'out/hull1e4c/json/J06-roi.roei.json', gt: 'groundtruth/J06.json', pixels: 'out/tap/J06-pixels.json', manifestId: 'J06' },
  { id: 'J06-boeg', label: 'J06-boeg (2x, boeg)', exp: 'out/boeg/J06-roi.roei.json', gt: 'groundtruth/J06-boeg.json', boatFrom: 'J06', manifestId: 'J06' },
  { id: 'J07', label: 'J07 (1x)', exp: 'out/hull1e4c/json/J07-roi.roei.json', gt: 'groundtruth/J07.json', pixels: 'out/tap/J07-pixels.json', manifestId: 'J07' },
]
