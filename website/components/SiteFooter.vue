<script setup lang="ts">
const t = useStrings()
</script>
<template>
  <footer class="site-footer">
    <div class="wrap">
      <p>{{ t.site.footerLine }}</p>
      <ul>
        <li><NuxtLink to="/analyse/">{{ t.site.footerAnalyse }}</NuxtLink></li>
        <li><NuxtLink to="/privacy/">{{ t.site.footerPrivacy }}</NuxtLink></li>
        <li><NuxtLink to="/hulp/">{{ t.site.footerHelp }}</NuxtLink></li>
      </ul>
    </div>
  </footer>
</template>
