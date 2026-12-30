<script setup lang="ts">
// A menu item with a few pages under it (disclosure pattern). The static HTML is a native <details>, so it also works
// without JavaScript; after hydration it becomes a button with aria-expanded, Escape, outside click and focus handling.
const props = defineProps<{ id: string; label: string; section: string; items: { to: string; label: string }[] }>()
const route = useRoute()
const active = computed(() => route.path.startsWith(props.section))

const enhanced = ref(false)
const open = ref(false)
const root = ref<HTMLElement>()
const button = ref<HTMLButtonElement>()

function onKeydown(e: KeyboardEvent) {
  if (e.key !== 'Escape' || !open.value) return
  open.value = false
  button.value?.focus()
}
function onPointerdown(e: PointerEvent) {
  if (!root.value?.contains(e.target as Node)) open.value = false
}
// Safari does not focus a clicked button or link: without a new focus target the click handling above decides.
function onFocusout(e: FocusEvent) {
  if (e.relatedTarget && !root.value?.contains(e.relatedTarget as Node)) open.value = false
}
watch(() => route.fullPath, () => { open.value = false })

onMounted(() => {
  open.value = root.value?.querySelector('details')?.open ?? false
  enhanced.value = true
  document.addEventListener('pointerdown', onPointerdown)
  document.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onPointerdown)
  document.removeEventListener('keydown', onKeydown)
})
</script>
<template>
  <li ref="root" class="sub" @focusout="onFocusout">
    <template v-if="enhanced">
      <button ref="button" type="button" class="toggle" :class="{ active }" :aria-expanded="open" :aria-controls="id" @click="open = !open">{{ label }}<span class="caret" aria-hidden="true" /></button>
      <ul v-show="open" :id="id" class="panel">
        <li v-for="i in items" :key="i.to"><NuxtLink :to="i.to" @click="open = false">{{ i.label }}</NuxtLink></li>
      </ul>
    </template>
    <details v-else>
      <summary class="toggle" :class="{ active }">{{ label }}<span class="caret" aria-hidden="true" /></summary>
      <ul :id="id" class="panel">
        <li v-for="i in items" :key="i.to"><NuxtLink :to="i.to">{{ i.label }}</NuxtLink></li>
      </ul>
    </details>
  </li>
</template>
