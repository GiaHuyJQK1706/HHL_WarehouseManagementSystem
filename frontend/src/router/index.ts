import { createRouter, createWebHistory } from 'vue-router'

import { useAuthStore } from '@/stores/auth'
import AppLayout from '@/components/AppLayout.vue'

// Danh sách màn hình theo thiết kế 2.4.1
const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue') },
    {
      path: '/',
      component: AppLayout,
      meta: { requiresAuth: true },
      children: [
        { path: '', redirect: '/orders' },
        { path: 'orders', name: 'orders', component: () => import('@/views/OrderListView.vue') },
        {
          path: 'orders/new',
          name: 'order-create',
          component: () => import('@/views/OrderCreateView.vue'),
        },
        {
          path: 'orders/:orderCode',
          name: 'order-detail',
          component: () => import('@/views/OrderDetailView.vue'),
          props: true,
        },
        { path: 'reports', name: 'reports', component: () => import('@/views/ReportView.vue') },
        // Trang 404 (thiết kế 2.4.1), nằm trong layout để vẫn có menu.
        {
          path: ':pathMatch(.*)*',
          name: 'not-found',
          component: () => import('@/views/NotFoundView.vue'),
        },
      ],
    },
  ],
})

// Route guard (2.11.4): chưa đăng nhập -> /login?redirect=...
router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.matched.some((r) => r.meta.requiresAuth) && !auth.isAuthenticated) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
})

export default router
