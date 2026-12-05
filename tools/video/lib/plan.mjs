// Beeldplan per video: welke scènes samen één beeldsegment vormen en waar het beeld vandaan komt (fase 2).
// kind: anim (canvas-animatie), clip (roeibeeld, gezichten onscherp, optioneel met overlay), phone/card (schermopname uit tools/video/out/work/rec), still (afbeelding)
const SCREEN = [0, 118, 1080, 2262] // schermopname zonder statusbalk en navigatiebalk
const cardOd = [0, 950, 1080, 1250]
const clipCrop = { x0: 370, sx: 2, y0: 250, zoom: 2, w: 960, h: 540 }
export const SLUG = { 'video-1': 'roei-coach-in-het-kort', 'video-2': 'opname-analyseren', 'video-3': 'o-diagram-lezen', 'video-4': 'onder-de-motorkap' }
export const PLAN = {
  'video-1': [
    { scenes: ['1.1'], kind: 'clip', ss: 5, crop: clipCrop },
    { scenes: ['1.2'], kind: 'clip', ss: 10, crop: clipCrop, overlay: 'skeletonOverlay' },
    { scenes: ['1.3'], kind: 'still', file: 'website/public/screenshots/live.webp', mode: 'card', title: 'Live', body: 'Tijdens de training: skelet, slagen per minuut en split', footer: 'Schermafbeelding uit de app' },
    { scenes: ['1.4'], kind: 'screen', take: 'select', ss: 4, speed: 2.2, mode: 'phone', title: 'Opname analyseren', body: 'Kies een video en tik op de roeier' },
    { scenes: ['1.5'], kind: 'screen', take: 'ergpm5', ss: 5, speed: 1, mode: 'phone', title: 'Ergometer', body: 'PM5 of WaterRower naast de video', footer: 'Demo-data. Roei-coach is niet verbonden aan Concept2 of WaterRower.' },
    { scenes: ['1.6'], kind: 'screen', take: 'odiagram', ss: 0.5, speed: 1, mode: 'card', crop: cardOd, title: 'Cijfers per haal', bullets: ['O-diagram', 'Rapport (pdf) om te delen'] },
    { scenes: ['1.7'], kind: 'anim', anim: 'endcard', params: { lines: ['Gratis voor Android', 'Alles blijft op je telefoon'], url: 'roei-coach.nl' } },
  ],
  'video-2': [
    { scenes: ['2.1', '2.2'], kind: 'anim', anim: 'goedbeeld', marks: { b: ['2.2'] } },
    { scenes: ['2.3'], kind: 'screen', take: 'home', ss: 0, speed: 1, mode: 'phone', title: 'Opname analyseren', body: 'Kies op het startscherm de stand en dan een video uit je galerij' },
    { scenes: ['2.4', '2.5'], kind: 'screen', take: 'select', ss: 3, speed: 0.6, mode: 'phone', title: 'Tik op de roeier', bullets: ['Het gestippelde kader is het startkader van de volgcamera', 'Optioneel: voetenbord aanwijzen'] },
    { scenes: ['2.6'], kind: 'screen', take: 'select', ss: 20, speed: 1, mode: 'phone', title: 'De analyse draait op je telefoon', body: 'Er gaat niets naar internet' },
    { scenes: ['2.7'], kind: 'screen', take: 'player', ss: 2, speed: 1, mode: 'phone', title: 'De speler', bullets: ['Volgcamera', 'Skelet', 'Spoor: hand of rug'] },
    { scenes: ['2.8', '2.9'], kind: 'screen', take: 'player', ss: 14, speed: 1, mode: 'card', crop: [0, 1120, 1080, 380], title: 'Krachtbron', bullets: ['Benen, rug en armen', 'Beweging, geen kracht', 'Grijs: niet toegewezen'] },
    { scenes: ['2.10'], kind: 'screen', take: 'overview', ss: 28, speed: 0.6, mode: 'card', crop: [0, 390, 1080, 1250], title: 'Tempo per haal', body: 'Een open, grijze stip is een onzekere haal' },
    { scenes: ['2.11'], kind: 'screen', take: 'overview', ss: 0.3, speed: 0.45, mode: 'card', crop: [0, 390, 1080, 1500], title: 'Kerngetallen', body: 'Een ≈ ervoor betekent: indicatief' },
    { scenes: ['2.12'], kind: 'screen', take: 'volgorde', ss: 0.5, speed: 0.8, mode: 'card', crop: [0, 390, 1080, 1950], title: 'Volgorde', body: 'Benen, rug, armen. Onder 50 ms telt niet; 50 tot 100 ms: mogelijk' },
    { scenes: ['2.13'], kind: 'screen', take: 'odiagram', ss: 0.5, speed: 1, mode: 'card', crop: cardOd, title: 'O-diagram', body: 'Uitleg in de volgende video' },
    { scenes: ['2.14'], kind: 'screen', take: 'report', ss: 0, speed: 1, mode: 'phone', crop: [0, 118, 1080, 1650], title: 'Rapport delen (pdf)', body: 'Via het deelmenu, alleen als jij dat kiest' },
    { scenes: ['2.15'], kind: 'anim', anim: 'endcard', params: { lines: ['Een hulpmiddel voor de coach', 'Geen vervanging van je oog'], url: 'roei-coach.nl', extra: ['Volgende video\'s: O-diagram lezen, onder de motorkap'] } },
  ],
  'video-3': [
    { scenes: ['3.1'], kind: 'screen', take: 'odiagram', ss: 0.5, speed: 1, mode: 'card', crop: cardOd, title: 'O-diagram', body: 'Wie doet wanneer werk?' },
    { scenes: ['3.2', '3.3', '3.4', '3.5', '3.6', '3.7'], kind: 'anim', anim: 'oloop', marks: { s32: ['3.2'], s33: ['3.3'], s34: ['3.4'], s35: ['3.5'], s36: ['3.6'], s37: ['3.7'] }, extra: { recover: 8 } },
    { scenes: ['3.8'], kind: 'screen', take: 'odiagram', ss: 5.5, speed: 1, mode: 'card', crop: cardOd, title: 'Gemiddeld of alle halen', body: 'Dicht bij elkaar: regelmatig' },
    { scenes: ['3.9'], kind: 'screen', take: 'crewod', ss: 0.5, speed: 1, mode: 'card', crop: [0, 560, 1080, 1260], title: 'Ploeg', body: 'Elke plaats, met de slagroeier in grijs' },
    { scenes: ['3.10'], kind: 'anim', anim: 'endcard', params: { lines: ['Assen, kleuren, volgorde', 'Gespreksstof, geen meetinstrument'], url: 'roei-coach.nl' } },
  ],
  'video-4': [
    { scenes: ['4.1'], kind: 'anim', anim: 'stroom', params: { mode: 'intro', step: 1.4 } },
    { scenes: ['4.2'], kind: 'clip', ss: 7, crop: clipCrop, overlay: 'pose33', marks: { skel: ['4.2', 9.5], g0: ['4.2', 7], filter: ['4.2', 16.5] } },
    { scenes: ['4.3'], kind: 'clip', ss: 12, crop: clipCrop, overlay: 'hoeken', marks: { a: ['4.3', 1] } },
    { scenes: ['4.4', '4.5'], kind: 'anim', anim: 'slagen', marks: { catchEnd: 7, catchStart: 2, spm: ['4.4', 11], cal: ['4.5'] } },
    { scenes: ['4.6'], kind: 'anim', anim: 'segmenten', params: { frame: 2.6, t0: 2.3, t1: 4.6 }, marks: { a: ['4.6', 3] } },
    { scenes: ['4.7'], kind: 'screen', take: 'odiagram', ss: 0.5, speed: 1, mode: 'card', crop: cardOd, title: 'Blauw, oranje, rood', body: 'Benen tot ze gestrekt zijn. De rest: niet toegewezen' },
    { scenes: ['4.8'], kind: 'anim', anim: 'boot', marks: { dots: ['4.8', 6], foot: ['4.8', 3], fall: ['4.8', 13] } },
    { scenes: ['4.9'], kind: 'screen', take: 'player', ss: 11, speed: 1, mode: 'phone', title: 'Volgcamera en spoor', body: 'Het spoor blijft kloppen, ook als de camera meedraait' },
    { scenes: ['4.10'], kind: 'screen', take: 'crewsides', ss: 0.5, speed: 1, mode: 'card', crop: [0, 380, 1080, 1950], title: 'Boordroeien', body: 'Per plaats de kant van de riem' },
    { scenes: ['4.11'], kind: 'screen', take: 'overview', ss: 14, speed: 0.8, mode: 'card', crop: [0, 390, 1080, 1500], title: 'Controle per haal', body: 'Onzekere halen tellen niet mee' },
    { scenes: ['4.12'], kind: 'screen', take: 'ergstand', ss: 3, speed: 1, mode: 'phone', title: 'Ergometer via Bluetooth', body: 'Demo-data', footer: 'Roei-coach is niet verbonden aan Concept2 of WaterRower.' },
    { scenes: ['4.13'], kind: 'anim', anim: 'klokken', marks: { align: 7, curve: 12, slider: 17 } },
    { scenes: ['4.14'], kind: 'anim', anim: 'waterrower', marks: { br: 6 } },
    { scenes: ['4.15'], kind: 'anim', anim: 'privacy', marks: { cloud: 3, ble: 10, share: 13 } },
    { scenes: ['4.16'], kind: 'anim', anim: 'pdfnote', marks: { a: 2, b: 5 } },
    { scenes: ['4.17'], kind: 'anim', anim: 'stroom', params: { mode: 'outro' } },
  ],
}
export { SCREEN }
