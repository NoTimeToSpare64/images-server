import { createRouter, createWebHistory } from 'vue-router'

// Every page is its own chunk: the first visit only downloads the page that is opened.
const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/', name: 'home', component: () => import('@/views/HomeView.vue') },
    { path: '/gallery', name: 'gallery', component: () => import('@/views/GalleryView.vue') },
    {
      path: '/characters',
      name: 'characters',
      component: () => import('@/views/CharactersView.vue'),
    },
    // the old categories page (categories were replaced by characters)
    { path: '/category', redirect: '/characters' },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

export default router
