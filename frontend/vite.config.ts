import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      // Pass every /api request to the Spring Boot backend.
      // 127.0.0.1 on purpose: "localhost" can mean a different address on Windows,
      // and Docker only listens on 127.0.0.1.
      '/api': 'http://127.0.0.1:8080',
    },
  },
})