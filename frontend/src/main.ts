import '@fontsource-variable/public-sans'
import '@fontsource-variable/jetbrains-mono'
import 'vue-sonner/style.css'
import './style.css'

import { createPinia } from 'pinia'
import { createApp } from 'vue'
import App from './App.vue'
import { setUnauthorizedHandler } from './api/client'
import { initializeTheme } from './composables/useTheme'
import { i18n } from './i18n'
import router from './router'
import { useAuthStore } from './stores/auth'

initializeTheme()

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(i18n)
app.use(router)

setUnauthorizedHandler(() => {
  const auth = useAuthStore(pinia)
  auth.clearSession()
  const current = router.currentRoute.value
  if (current.name !== 'login') {
    void router.push({
      name: 'login',
      query: { redirect: current.fullPath, expired: '1' },
    })
  }
})

app.mount('#app')
