<script setup lang="ts">
const t = useStrings()
// Bare pages (definePageMeta({ bare: true })) get no skip link, header or footer.
const route = useRoute()
</script>
<template>
  <a v-if="!route.meta.bare" class="skip" href="#inhoud">{{ t.site.skip }}</a>
  <SiteHeader v-if="!route.meta.bare" />
  <main id="inhoud" tabindex="-1"><NuxtPage /></main>
  <SiteFooter v-if="!route.meta.bare" />
</template>
