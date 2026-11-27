import { createSSRApp } from 'vue'
import App from './App.vue'
import i18n from './i18n'
import './styles/brutal/index.css'
import './styles/dialog.css'

export function createApp() {
  const app = createSSRApp(App)
  app.use(i18n)
  return {
    app
  }
}
