<script setup lang="ts">
import { SITE } from '~/i18n/site'
// The Android and iOS apps open this page. Google Play forbids app links to pages that eventually lead to a
// donation or payment method, so this page must stay a dead end: no menu, no footer, no links except mailto.
definePageMeta({ bare: true })
const t = useStrings()
const p = t.privacy
usePageSeo(p.seoTitle, p.seoDescription, '/privacy/')
const sections = [
  ['who', p.whoTitle, p.who], ['ondevice', p.onDeviceTitle, p.onDevice], ['delen', p.sharingTitle, p.sharing], ['winkels', p.storesTitle, p.stores],
  ['tracking', p.noTrackingTitle, p.noTracking], ['mensen', p.peopleTitle, p.people], ['kinderen', p.childrenTitle, p.children],
  ['webanalyse', p.webAnalyseTitle, p.webAnalyse], ['website', p.websiteTitle, p.website]
] as const
</script>
<template>
  <div class="wrap prose" style="padding-top: 2rem">
    <h1>{{ p.title }}</h1>
    <p class="note">{{ p.updated }}: {{ SITE.privacyUpdated }}. {{ p.versionNote }} {{ SITE.appVersion }}.</p>

    <p>{{ p.appliesTo }}</p>

    <h2>{{ p.summaryTitle }}</h2>
    <ul><li v-for="i in p.summary" :key="i">{{ i }}</li></ul>

    <h2>{{ p.whoTitle }}</h2>
    <p>{{ p.who }}</p>

    <h2 id="machtigingen">{{ p.permissionsTitle }}</h2>
    <p>{{ p.permissionsIntro }}</p>
    <div class="table-wrap">
      <table>
        <thead><tr><th scope="col">{{ p.permissionsHead.permission }}</th><th scope="col">{{ p.permissionsHead.why }}</th><th scope="col">{{ p.permissionsHead.where }}</th></tr></thead>
        <tbody><tr v-for="r in p.permissions" :key="r.name"><th scope="row">{{ r.name }}</th><td>{{ r.why }}</td><td>{{ r.where }}</td></tr></tbody>
      </table>
    </div>

    <h2>{{ p.dataTitle }}</h2>
    <ul><li v-for="i in p.dataItems" :key="i">{{ i }}</li></ul>

    <template v-for="[id, title, text] in sections.slice(1)" :key="id">
      <h2 :id="id">{{ title }}</h2>
      <p>{{ text }}</p>
    </template>

    <h2 id="contact">{{ p.rightsTitle }}</h2>
    <p>{{ p.rights }}</p>
    <p>
      <strong>{{ p.contactLabel }}:</strong>
      {{ SITE.contactName }},
      <a :href="`mailto:${SITE.contactEmail}`" data-testid="contact-email">{{ SITE.contactEmail }}</a>
    </p>

    <h2>{{ p.changesTitle }}</h2>
    <p>{{ p.changes }}</p>
  </div>
</template>
