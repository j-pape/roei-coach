import { defaultLocale, locales } from '~/i18n'

/** Teksten voor de huidige taal. Nu alleen Nederlands; later via een routeprefix (/en/). */
export function useStrings() {
  return locales[defaultLocale]
}
