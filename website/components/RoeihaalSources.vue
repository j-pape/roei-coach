<script setup lang="ts">
// The start page passes its own content in the same shape.
const props = defineProps<{ content?: ReturnType<typeof useStrings>['roeistart']['sources'] }>()
const t = useStrings()
const s = props.content ?? t.roeihaal.sources
</script>
<template>
  <section id="bronnen" class="rh-sources alt" aria-labelledby="h-bronnen">
    <div class="wrap">
      <h2 id="h-bronnen">{{ s.title }}</h2>
      <div class="src">
        <div>
          <h3>{{ s.measuredTitle }}</h3>
          <ul><li v-for="i in s.measured" :key="i.text">{{ i.text }} <a :href="`#bron-${i.ref}`">[{{ i.ref }}]</a></li></ul>
        </div>
        <div>
          <h3>{{ s.calculatedTitle }}</h3>
          <ul><li v-for="i in s.calculated" :key="i">{{ i }}</li></ul>
          <p>{{ s.calculatedNote }}</p>
        </div>
        <div>
          <h3>{{ s.assumedTitle }}</h3>
          <ul><li v-for="i in s.assumed" :key="i">{{ i }}</li></ul>
        </div>
      </div>
      <h3>{{ s.compareTitle }}</h3>
      <p v-for="p in s.compare" :key="p">{{ p }}</p>
      <h3>{{ s.literatureTitle }}</h3>
      <p class="note">{{ t.site.newTabNote }}</p>
      <ol>
        <li v-for="(l, i) in s.literature" :id="`bron-${i + 1}`" :key="l.url">{{ l.authors }} <a :href="l.url" target="_blank" rel="noopener noreferrer">{{ l.title }}</a>{{ l.rest }}</li>
      </ol>
    </div>
  </section>
</template>
<style scoped>
.src { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 18rem), 1fr)); gap: 0.5rem 2rem; }
ul, ol { padding-left: 1.3rem; margin-top: 0; }
li { margin-bottom: 0.4rem; }
li:target { outline: 2px solid var(--accent); outline-offset: 4px; }
p, ol { max-width: 68ch; }
a { overflow-wrap: anywhere; }
.rh-sources { margin-bottom: -2rem; }
</style>
