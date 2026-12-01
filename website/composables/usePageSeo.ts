import { SITE } from '~/i18n/site'

/** Titel, beschrijving, canonical en Open Graph voor een pagina. */
export function usePageSeo(title: string, description: string, path: string) {
  const url = SITE.url + path
  useHead({ title, link: [{ rel: 'canonical', href: url }] })
  useSeoMeta({
    description,
    ogTitle: title,
    ogDescription: description,
    ogType: 'website',
    ogUrl: url,
    ogLocale: 'nl_NL',
    ogSiteName: 'Roei-coach',
    twitterCard: 'summary'
  })
}
