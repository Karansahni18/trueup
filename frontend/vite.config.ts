import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      // Pass every /api request to the Spring Boot backend.
      // 127.0.0.1 on purpose: "localhost" can mean a different address on Windows,
      // and Docker only listens on 127.0.0.1.
      // The Host header is left as localhost:5173 on purpose: the backend checks that browser
      // requests come from the site's own address, and sign-in cookies stay on this one origin.
      '/api': 'http://127.0.0.1:8080',
    },
  },
})