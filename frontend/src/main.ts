import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
// Chữ có sẵn của Element Plus (phân trang "Tổng", "/trang", bảng rỗng…) bằng tiếng Việt.
import vi from 'element-plus/es/locale/lang/vi'
import 'element-plus/dist/index.css'
import '@/assets/main.css'

import App from './App.vue'
import router from './router'

const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(ElementPlus, { locale: vi })

app.mount('#app')
