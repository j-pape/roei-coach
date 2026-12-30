// Instellingen van de site. Eén plek, zodat er niets verspreid in pagina's staat.
export const SITE = {
  url: 'https://roei-coach.nl',
  // Contact voor privacyvragen: alleen op de privacyverklaring getoond (door de coach opgegeven voor de website).
  contactName: 'Jos Pape',
  contactEmail: 'jospape@hotmail.com',
  // TODO(coach): Play Store-URL zodra de app live is. Leeg = knop "binnenkort" (niet klikbaar).
  playStoreUrl: '',
  // Voluntary donation link, shown on the homepage only (never in shared layout: Google Play policy, see README).
  // scripts/check-links.mjs and tests/browser/site.spec.ts repeat this URL on purpose.
  donateUrl: 'https://www.paypal.com/donate/?business=P6846Q29HZSME&no_recurring=1&item_name=Een+kop+koffie+%281%2C50%29+helpt+al+om+alle+apps+up-and-running+te+houden+zonder+advertenties&currency_code=EUR',
  // Datum van de laatste wijziging van de privacyverklaring (nalopen voor publicatie).
  privacyUpdated: '30 december 2026',
  appVersion: '1.0.1'
}
