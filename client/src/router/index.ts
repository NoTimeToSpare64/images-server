import { createRouter, createWebHistory } from 'vue-router'

import { trackPageView } from '@/api/visits'
import { useAuth } from '@/stores/auth'

declare module 'vue-router' {
  interface RouteMeta {
    /** Only for administrators; others are sent to the home page */
    admin?: boolean
  }
}

// Every page is its own chunk: the first visit only downloads the page that is opened.
const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/', name: 'home', component: () => import('@/views/HomeView.vue') },
    { path: '/gallery', name: 'gallery', component: () => import('@/views/GalleryView.vue') },
    // an image on its own page (the alternative to the viewer; the gallery filters stay in the query)
    {
      path: '/images/:id',
      name: 'image',
      component: () => import('@/views/ImageView.vue'),
      props: true,
    },
    {
      path: '/characters',
      name: 'characters',
      component: () => import('@/views/CharactersView.vue'),
    },
    {
      path: '/dashboard',
      name: 'dashboard',
      component: () => import('@/views/DashboardView.vue'),
      meta: { admin: true },
    },
    // the old categories page (categories were replaced by characters)
    { path: '/category', redirect: '/characters' },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach(async (to) => {
  if (!to.meta.admin) return true
  const auth = useAuth()
  await auth.whenLoaded()
  return auth.admin ? true : { name: 'home' }
})

// Visitor statistics: one page view per page, not for every filter change (query string)
router.afterEach((to, from, failure) => {
  if (failure) return
  const initial = from.matched.length === 0
  if (initial || to.path !== from.path) {
    // every image page counts as the same page; the image itself is counted as an image view
    trackPageView(to.name === 'image' ? '/images' : to.path)
  }
})

export default router
