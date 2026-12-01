<script setup lang="ts">
import { SITE } from '~/i18n/site'
const t = useStrings()
</script>
<template>
  <div>
    <a v-if="SITE.playStoreUrl" class="btn light" :href="SITE.playStoreUrl" rel="noopener">{{ t.playStore.available }}</a>
    <span v-else class="btn" role="link" aria-disabled="true" data-testid="playstore-soon">{{ t.playStore.soon }}</span>
    <p v-if="!SITE.playStoreUrl" class="note">{{ t.playStore.soonNote }}</p>
  </div>
</template>
