import 'vuetify/styles'

import { createVuetify } from 'vuetify'
import { aliases, mdi } from 'vuetify/iconsets/mdi-svg'
import { en } from 'vuetify/locale'

/**
 * Vuetify configuration: dark theme with a green accent (as in the design) plus a light theme,
 * English texts and SVG icons (@mdi/js) so that only the icons that are used end up in the build.
 * The chosen theme is remembered in the displayPrefs store and applied in App.vue.
 */
export default createVuetify({
  theme: {
    // Dark by default, as in the design; colors from the Vue palette (base.css) with a green accent.
    // App.vue switches to the theme saved in the display preferences before the first render.
    defaultTheme: 'dark',
    themes: {
      dark: {
        colors: {
          primary: '#4ade80',
          secondary: '#a3a3a3',
          background: '#181818', // --vt-c-black
          surface: '#222222', // --vt-c-black-soft
          'surface-variant': '#282828', // --vt-c-black-mute
          'on-background': '#ffffff',
          'on-surface': '#ffffff',
          error: '#f87171',
          success: '#4ade80',
        },
        variables: {
          'border-color': '#545454', // --vt-c-divider-dark
          'border-opacity': 0.48,
        },
      },
      light: {
        colors: {
          primary: '#16a34a',
          secondary: '#525252',
          // a soft grey page, so white surfaces (app bar, cards, the home frame) stand out
          background: '#f3f4f3',
          surface: '#ffffff', // --vt-c-white
          'surface-variant': '#f2f2f2', // --vt-c-white-mute
          'on-background': '#2c3e50', // --vt-c-indigo
          'on-surface': '#2c3e50',
          error: '#dc2626',
          success: '#16a34a',
        },
        variables: {
          'border-color': '#3c3c3c', // --vt-c-divider-light
          'border-opacity': 0.12,
        },
      },
    },
  },
  icons: {
    defaultSet: 'mdi',
    aliases,
    sets: { mdi },
  },
  locale: {
    locale: 'en',
    messages: { en },
  },
  date: {
    locale: { en: 'en-GB' },
  },
  defaults: {
    global: { ripple: false },
    VBtn: { class: 'text-none', rounded: 'lg' },
    VCard: { rounded: 'lg' },
    VTextField: { variant: 'outlined', density: 'comfortable', hideDetails: true },
    VSelect: { variant: 'outlined', density: 'comfortable', hideDetails: true },
    VAutocomplete: { variant: 'outlined', density: 'comfortable', hideDetails: true },
    VCombobox: { variant: 'outlined', density: 'comfortable', hideDetails: true },
    VDateInput: { variant: 'outlined', density: 'comfortable', hideDetails: true },
    VChip: { rounded: 'pill' },
  },
})
