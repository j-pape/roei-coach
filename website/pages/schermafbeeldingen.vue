<script setup lang="ts">
import { visibleShots } from '~/data/screenshots'
const t = useStrings()
const s = t.shots
usePageSeo(s.seoTitle, s.seoDescription, '/schermafbeeldingen/')
const groups = (['live', 'analyse', 'crew'] as const).map((g) => ({ id: g, title: s.groups[g], shots: visibleShots().filter((x) => x.group === g) })).filter((g) => g.shots.length)
</script>
<template>
  <div class="wrap" style="padding-top: 2rem">
    <h1>{{ s.title }}</h1>
    <p class="prose">{{ s.lead }}</p>
    <section v-for="g in groups" :key="g.id" :aria-labelledby="`g-${g.id}`">
      <h2 :id="`g-${g.id}`">{{ g.title }}</h2>
      <ul class="gallery">
        <li v-for="(sh, i) in g.shots" :key="sh.id" :class="{ wide: sh.width > sh.height }">
          <ShotFigure :shot="sh" :eager="g.id === 'live' && i < 2" />
        </li>
      </ul>
    </section>
    <PlayStoreButton />
  </div>
</template>
