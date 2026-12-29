// Custom page meta (definePageMeta). `bare` renders the page without skip link, header and footer (see app.vue).
declare module '#app' {
  interface PageMeta {
    bare?: boolean
  }
}
declare module 'vue-router' {
  interface RouteMeta {
    bare?: boolean
  }
}
export {}
