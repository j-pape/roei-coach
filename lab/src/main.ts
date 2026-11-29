import { createApp } from 'vue'
import App from './ui/App.vue'
import './ui/style.css'
import { installDebugApi } from './ui/debugApi'

installDebugApi()

createApp(App).mount('#app')
