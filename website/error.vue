<script setup lang="ts">
const t = useStrings()
useHead({ title: `${t.site.notFoundTitle} | ${t.site.name}`, meta: [{ name: 'robots', content: 'noindex' }] })
</script>
<template>
  <div>
    <SiteHeader />
    <main id="inhoud" class="wrap" style="padding: 3rem 1rem">
      <h1>{{ t.site.notFoundTitle }}</h1>
      <p>{{ t.site.notFoundText }}</p>
      <p><a href="/">{{ t.site.notFoundBack }}</a></p>
    </main>
    <SiteFooter />
  </div>
</template>
