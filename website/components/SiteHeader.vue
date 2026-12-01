<script setup lang="ts">
const t = useStrings()
const items = [
  { to: '/', label: t.site.nav.home },
  { to: '/schermafbeeldingen/', label: t.site.nav.shots },
  { to: '/hulp/', label: t.site.nav.help },
  { to: '/privacy/', label: t.site.nav.privacy }
]
</script>
<template>
  <header class="site-header">
    <div class="wrap">
      <NuxtLink to="/" class="brand"><img src="/icon.svg" alt="" width="32" height="32" />{{ t.site.name }}</NuxtLink>
      <nav :aria-label="t.site.navLabel">
        <ul class="nav">
          <li v-for="i in items" :key="i.to"><NuxtLink :to="i.to">{{ i.label }}</NuxtLink></li>
        </ul>
      </nav>
    </div>
  </header>
</template>
