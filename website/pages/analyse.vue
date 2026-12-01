<script setup lang="ts">
const t = useStrings()
const a = t.analyse
usePageSeo(a.seoTitle, a.seoDescription, '/analyse/')
</script>
<template>
  <div class="wrap analyse">
    <div class="intro prose">
      <h1>{{ a.title }}</h1>
      <p>{{ a.lead }}</p>
      <p class="privacy" data-testid="privacy-statement"><strong>{{ a.privacy }}</strong> {{ a.privacyMore }} <NuxtLink to="/privacy/#webanalyse">{{ a.privacyLink }}</NuxtLink>.</p>
      <p class="note">{{ a.onlySide }}</p>
      <h2>{{ a.tipsTitle }}</h2>
      <ul><li v-for="i in a.tips" :key="i">{{ i }}</li></ul>
      <p><NuxtLink to="/hulp/">{{ a.tipsHelp }}</NuxtLink>.</p>
    </div>

    <ClientOnly>
      <AnalyseApp />
      <template #fallback><p class="note" data-testid="loading">{{ a.loading }} {{ a.noscript }}</p></template>
    </ClientOnly>

    <div class="prose after">
      <p class="note">{{ a.browserNote }}</p>
      <h2>{{ a.licensesTitle }}</h2>
      <p>{{ a.licenses }}</p>
    </div>
  </div>
</template>
<style scoped>
.analyse { padding-top: 2rem; padding-bottom: 2rem; }
.intro { margin-bottom: 1.5rem; }
.privacy { background: #e8f6ee; border: 1px solid #2a8a55; border-radius: var(--radius); padding: 0.8rem 1rem; }
.after { margin-top: 2.5rem; }
</style>
