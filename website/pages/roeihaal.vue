<script setup lang="ts">
const t = useStrings()
const r = t.roeihaal
usePageSeo(r.seoTitle, r.seoDescription, '/roeihaal/')
</script>
<template>
  <div class="roeihaal">
    <div class="wrap intro">
      <h1>{{ r.title }}</h1>
      <p>{{ r.lead }}</p>
    </div>
    <!-- The simulator renders several roots on purpose: its sticky control bar then sticks for the whole page. -->
    <RoeihaalSimulator />
    <RoeihaalSources />
  </div>
</template>
<style scoped>
.intro { padding-top: 2rem; }
</style>
