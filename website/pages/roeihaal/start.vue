<script setup lang="ts">
const t = useStrings()
const r = t.roeistart
usePageSeo(r.seoTitle, r.seoDescription, '/roeihaal/start/')
</script>
<template>
  <div class="roeistart">
    <div class="wrap intro">
      <h1>{{ r.title }}</h1>
      <p>{{ r.lead }}</p>
      <p>{{ r.backText }} <NuxtLink to="/roeihaal/">{{ r.backLink }}</NuxtLink></p>
    </div>
    <RoeihaalStart />
    <RoeihaalSources :content="r.sources" />
  </div>
</template>
<style scoped>
.intro { padding-top: 2rem; }
.intro p { max-width: 68ch; }
</style>
