<script setup lang="ts">
const t = useStrings()
</script>
<template>
  <a class="skip" href="#inhoud">{{ t.site.skip }}</a>
  <SiteHeader />
  <main id="inhoud" tabindex="-1"><NuxtPage /></main>
  <SiteFooter />
</template>
