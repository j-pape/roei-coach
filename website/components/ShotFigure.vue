<script setup lang="ts">
import type { Shot } from '~/data/screenshots'
const props = defineProps<{ shot: Shot; eager?: boolean }>()
const t = useStrings()
const text = computed(() => (t.shots.items as Record<string, { alt: string; caption: string }>)[props.shot.id] ?? { alt: '', caption: '' })
</script>
<template>
  <figure>
    <img :src="`/screenshots/${shot.file}`" :alt="text.alt" :width="shot.width" :height="shot.height" :loading="eager ? 'eager' : 'lazy'" decoding="async" />
    <figcaption>{{ text.caption }}</figcaption>
  </figure>
</template>
