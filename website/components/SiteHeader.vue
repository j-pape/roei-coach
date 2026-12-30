<script setup lang="ts">
const t = useStrings()
const items = [
  { to: '/', label: t.site.nav.home },
  { to: '/analyse/', label: t.site.nav.analyse },
  { to: '/video/', label: t.site.nav.video },
  {
    to: '/roeihaal/', label: t.site.nav.roeihaal,
    pages: [{ to: '/roeihaal/', label: t.site.nav.roeihaalBoat }, { to: '/roeihaal/start/', label: t.site.nav.roeihaalStart }]
  },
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
          <template v-for="i in items" :key="i.to">
            <NavSubmenu v-if="i.pages" id="menu-roeihaal" :label="i.label" :section="i.to" :items="i.pages" />
            <li v-else><NuxtLink :to="i.to">{{ i.label }}</NuxtLink></li>
          </template>
        </ul>
      </nav>
    </div>
  </header>
</template>
