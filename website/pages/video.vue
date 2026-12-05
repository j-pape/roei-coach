<script setup lang="ts">
import { VIDEO_SLUGS } from '~/data/videos'
const t = useStrings()
const v = t.video
usePageSeo(v.seoTitle, v.seoDescription, '/video/')
const items = VIDEO_SLUGS.map((slug) => ({ slug, ...(v.items as Record<string, { title: string; duration: string; text: string }>)[slug]! }))
</script>
<template>
  <div class="wrap" style="padding-top: 2rem">
    <h1>{{ v.title }}</h1>
    <p class="prose">{{ v.lead }}</p>
    <section v-for="i in items" :key="i.slug" :aria-labelledby="`v-${i.slug}`" class="video-item" :data-testid="`video-${i.slug}`">
      <h2 :id="`v-${i.slug}`">{{ i.title }}</h2>
      <p class="note">{{ v.duration }}: {{ i.duration }}</p>
      <video controls preload="none" playsinline :poster="`/video/${i.slug}-poster.jpg`" :aria-labelledby="`v-${i.slug}`">
        <source :src="`/video/${i.slug}.mp4`" type="video/mp4" />
        <track kind="subtitles" srclang="nl" :label="v.captionsTrack" :src="`/video/${i.slug}.nl.vtt`" />
        {{ v.fallback }}
      </video>
      <p class="prose">{{ i.text }}</p>
      <p class="note">{{ v.captionsHint }} <a :href="`/video/${i.slug}.nl.srt`" download>{{ v.captionsDownload }}</a></p>
    </section>
    <PlayStoreButton />
  </div>
</template>
