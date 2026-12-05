// Uitlegvideo's op /video/. Bestanden: public/video/<slug>.mp4, <slug>-poster.jpg, <slug>.nl.vtt en <slug>.nl.srt (MP4 staat niet in git).
// Titel, duur en omschrijving staan in i18n/nl.ts onder `video.items`.
export const VIDEO_SLUGS = ['roei-coach-in-het-kort', 'opname-analyseren', 'o-diagram-lezen', 'onder-de-motorkap'] as const
export type VideoSlug = (typeof VIDEO_SLUGS)[number]
