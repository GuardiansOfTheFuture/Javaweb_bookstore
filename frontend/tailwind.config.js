/** @type {import('tailwindcss').Config} */
export default {
  darkMode: 'class',
  content: ['./index.html', './src/**/*.{vue,js,ts,jsx,tsx}'],
  theme: {
    extend: {
      colors: {
        canvas: 'rgb(var(--canvas) / <alpha-value>)',
        surface: 'rgb(var(--surface) / <alpha-value>)',
        ink: 'rgb(var(--ink) / <alpha-value>)',
        muted: 'rgb(var(--muted) / <alpha-value>)',
        line: 'rgb(var(--line) / <alpha-value>)',
        camel: 'rgb(var(--camel) / <alpha-value>)',
        primary: 'rgb(var(--primary) / <alpha-value>)',
        'primary-deep': 'rgb(var(--primary-deep) / <alpha-value>)',
        secondary: 'rgb(var(--secondary) / <alpha-value>)',
        accent: 'rgb(var(--accent) / <alpha-value>)',
        'accent-silver': 'rgb(var(--accent-silver) / <alpha-value>)',
        'accent-muted': 'rgb(var(--accent-muted) / <alpha-value>)',
        'accent-soft': 'rgb(var(--accent-soft) / <alpha-value>)',
        mist: 'rgb(var(--mist) / <alpha-value>)',
        'on-primary': 'rgb(var(--on-primary) / <alpha-value>)',
        'brand': 'rgb(var(--brand) / <alpha-value>)',
        'brand-text': 'rgb(var(--brand-text) / <alpha-value>)',
        'brand-hover': 'rgb(var(--brand-hover) / <alpha-value>)',
        'brand-soft': 'rgb(var(--brand-soft) / <alpha-value>)',
        'on-brand': 'rgb(var(--on-brand) / <alpha-value>)',
        'preview-teal': 'rgb(var(--preview-teal) / <alpha-value>)',
        'preview-teal-text': 'rgb(var(--preview-teal-text) / <alpha-value>)',
        'preview-teal-soft': 'rgb(var(--preview-teal-soft) / <alpha-value>)',
      },
      fontFamily: {
        display: ['"Noto Serif SC"', '"Source Han Serif SC"', '"Songti SC"', '"STSong"', 'Georgia', 'serif'],
        serif: ['"Noto Serif SC"', '"Source Han Serif SC"', '"Songti SC"', '"STSong"', 'Georgia', 'serif'],
        sans: ['Inter', '"PingFang SC"', '"Microsoft YaHei"', 'system-ui', 'sans-serif'],
      },
      boxShadow: {
        soft: '0 2px 10px -8px rgba(21, 22, 24, 0.08)',
        lift: '0 6px 18px -14px rgba(21, 22, 24, 0.12)',
        glass: '0 6px 24px -16px rgba(21, 22, 24, 0.12)',
      },
      borderRadius: {
        '2xl': '0.75rem',
        '3xl': '1rem',
      },
    },
  },
  plugins: [],
}
