<script setup lang="ts">
import { SHOTS } from '~/data/screenshots'
import { SITE } from '~/i18n/site'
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
          <div class="btn-row"><PlayStoreButton /><NuxtLink to="/analyse/" class="btn light" data-testid="home-analyse">{{ h.webAnalyseButton }}</NuxtLink></div>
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

    <section aria-labelledby="h-web">
      <div class="wrap prose">
        <h2 id="h-web">{{ h.webAnalyseTitle }}</h2>
        <p>{{ h.webAnalyseText }}</p>
        <p><NuxtLink to="/analyse/">{{ h.ctaLinks.analyse }}</NuxtLink></p>
      </div>
    </section>

    <section aria-labelledby="h-video">
      <div class="wrap teaser">
        <NuxtLink to="/video/" class="poster" data-testid="home-video-poster"><img src="/video/roei-coach-in-het-kort-poster.jpg" :alt="h.videoAlt" width="1920" height="1080" loading="lazy" decoding="async" /></NuxtLink>
        <div class="prose">
          <h2 id="h-video">{{ h.videoTitle }}</h2>
          <p>{{ h.videoText }}</p>
          <p><NuxtLink to="/video/" data-testid="home-video">{{ h.videoLink }}</NuxtLink></p>
        </div>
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
          <NuxtLink to="/analyse/">{{ h.ctaLinks.analyse }}</NuxtLink>
          <NuxtLink to="/video/">{{ h.ctaLinks.video }}</NuxtLink>
          <NuxtLink to="/schermafbeeldingen/">{{ h.ctaLinks.shots }}</NuxtLink>
          <NuxtLink to="/hulp/">{{ h.ctaLinks.help }}</NuxtLink>
        </p>
      </div>
    </section>

    <!-- Homepage only: the apps may not link to any page that leads here (see README). -->
    <section class="donate" aria-labelledby="h-donate">
      <div class="wrap prose">
        <h2 id="h-donate">{{ h.donate.title }}</h2>
        <p class="note">{{ h.donate.text }}</p>
        <a class="btn light" :href="SITE.donateUrl" rel="noopener noreferrer" data-testid="donate">{{ h.donate.button }}</a>
      </div>
    </section>
  </div>
</template>
