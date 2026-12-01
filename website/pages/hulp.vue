<script setup lang="ts">
const t = useStrings()
const h = t.help
usePageSeo(h.seoTitle, h.seoDescription, '/hulp/')
const s = h.sections
const toc = [
  ['camera', s.camera.title], ['tik', s.tap.title], ['voetenbord', s.footboard.title],
  ['ploeg', s.crew.title], ['lezen', s.reading.title], ['delen', s.sharing.title]
] as const
</script>
<template>
  <div class="wrap prose" style="padding-top: 2rem">
    <h1>{{ h.title }}</h1>
    <p>{{ h.lead }}</p>
    <nav class="toc" :aria-label="h.toc">
      <strong>{{ h.toc }}</strong>
      <ul><li v-for="[id, label] in toc" :key="id"><a :href="`#${id}`">{{ label }}</a></li></ul>
    </nav>

    <h2 id="camera">{{ s.camera.title }}</h2>
    <p>{{ s.camera.intro }}</p>
    <ul><li v-for="i in s.camera.items" :key="i">{{ i }}</li></ul>

    <h2 id="tik">{{ s.tap.title }}</h2>
    <p>{{ s.tap.intro }}</p>
    <ul><li v-for="i in s.tap.items" :key="i">{{ i }}</li></ul>

    <h2 id="voetenbord">{{ s.footboard.title }}</h2>
    <p>{{ s.footboard.text }}</p>

    <h2 id="ploeg">{{ s.crew.title }}</h2>
    <p>{{ s.crew.text }}</p>

    <h2 id="lezen">{{ s.reading.title }}</h2>
    <dl class="terms">
      <template v-for="i in s.reading.items" :key="i.term"><dt>{{ i.term }}</dt><dd>{{ i.text }}</dd></template>
    </dl>

    <h2 id="delen">{{ s.sharing.title }}</h2>
    <p>{{ s.sharing.text }}</p>

    <h2>{{ h.contactTitle }}</h2>
    <p>{{ h.contactText }} <NuxtLink to="/privacy/#contact">{{ t.site.footerPrivacy }}</NuxtLink>.</p>
  </div>
</template>
