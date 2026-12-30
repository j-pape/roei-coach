<script setup lang="ts">
const t = useStrings()
const items = [
  { to: '/', label: t.site.nav.home },
  { to: '/analyse/', label: t.site.nav.analyse },
  { to: '/video/', label: t.site.nav.video },
  { to: '/roeihaal/', label: t.site.nav.roeihaal },
  { to: '/schermafbeeldingen/', label: t.site.nav.shots },
  { to: '/hulp/', label: t.site.nav.help },
  { to: '/privacy/', label: t.site.nav.privacy }
]
</script>
<template>
  <header class="site-header">
    <div class="wrap">
      <NuxtLink to="/" class="brand" :aria-label="t.site.name"><img src="/icon.svg" alt="" width="40" height="40" /><span class="wordmark" aria-hidden="true">Roei<span class="dash">-</span>coach</span></NuxtLink>
      <nav :aria-label="t.site.navLabel">
        <ul class="nav">
          <li v-for="i in items" :key="i.to"><NuxtLink :to="i.to">{{ i.label }}</NuxtLink></li>
        </ul>
      </nav>
    </div>
  </header>
</template>
