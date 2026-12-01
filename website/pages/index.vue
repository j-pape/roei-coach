<script setup lang="ts">
import { SHOTS } from '~/data/screenshots'
const t = useStrings()
const h = t.home
usePageSeo(h.seoTitle, h.seoDescription, '/')
const hero = SHOTS.find((s) => s.id === 'home')!
</script>
<template>
  <div>
    <section class="hero" aria-labelledby="h-hero">
      <div class="wrap hero-grid">
        <div>
          <h1 id="h-hero">{{ h.heroTitle }}</h1>
          <p class="lead">{{ h.heroLead }}</p>
          <div class="btn-row"><PlayStoreButton /></div>
        </div>
        <figure>
          <img class="phone" :src="`/screenshots/${hero.file}`" :alt="h.heroAlt" :width="hero.width" :height="hero.height" fetchpriority="high" />
        </figure>
      </div>
    </section>

    <section aria-labelledby="h-free">
      <div class="wrap">
        <h2 id="h-free">{{ h.freeTitle }}</h2>
        <ul class="cards">
          <li v-for="i in h.freeItems" :key="i.title" class="card"><h3>{{ i.title }}</h3><p>{{ i.text }}</p></li>
        </ul>
      </div>
    </section>

    <section class="alt" aria-labelledby="h-for">
      <div class="wrap prose">
        <h2 id="h-for">{{ h.forTitle }}</h2>
        <p>{{ h.forText }}</p>
      </div>
    </section>

    <section aria-labelledby="h-modes">
      <div class="wrap">
        <h2 id="h-modes">{{ h.modesTitle }}</h2>
        <ul class="cards">
          <li v-for="m in h.modes" :key="m.id" class="card" :data-mode="m.id">
            <h3>{{ m.name }}</h3>
            <p class="lead">{{ m.lead }}</p>
            <ul><li v-for="it in m.items" :key="it">{{ it }}</li></ul>
          </li>
        </ul>
      </div>
    </section>

    <section class="alt" aria-labelledby="h-rel" id="betrouwbaarheid">
      <div class="wrap prose">
        <h2 id="h-rel">{{ h.reliabilityTitle }}</h2>
        <p>{{ h.reliabilityIntro }}</p>
        <ul class="reliability">
          <li v-for="p in h.reliabilityPoints" :key="p.title"><strong>{{ p.title }}.</strong> {{ p.text }}</li>
        </ul>
      </div>
    </section>

    <section aria-labelledby="h-cta">
      <div class="wrap prose">
        <h2 id="h-cta">{{ h.ctaTitle }}</h2>
        <p>{{ h.ctaText }}</p>
        <PlayStoreButton />
        <p class="btn-row">
          <NuxtLink to="/schermafbeeldingen/">{{ h.ctaLinks.shots }}</NuxtLink>
          <NuxtLink to="/hulp/">{{ h.ctaLinks.help }}</NuxtLink>
        </p>
      </div>
    </section>
  </div>
</template>
