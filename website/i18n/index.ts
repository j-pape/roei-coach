import { nl, type Strings } from './nl'

// Taal toevoegen: maak i18n/en.ts (`export const en: Strings = { ... }`) en zet hem hier bij.
export const locales = { nl } satisfies Record<string, Strings>
export type Locale = keyof typeof locales
export const defaultLocale: Locale = 'nl'
