import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'

// Console de gerenciamento (Sec18.7): em producao o NGINX serve o admin-web e repassa /admin/* para o
// admin-api no mesmo origin (sem CORS, ver Main.kt do admin-api). Em desenvolvimento o proxy abaixo faz o
// mesmo papel para o `npm run dev`.
export default defineConfig({
  plugins: [react()],
  server: {
    // Ambiente de desenvolvimento em Docker (docker-compose.devenv.yml): o Docker Desktop no Windows nao
    // propaga inotify de edicoes no NTFS, entao o watcher usa polling quando VITE_USE_POLLING=true. So
    // afeta o servidor de dev; o `vite build` ignora "server".
    watch: process.env.VITE_USE_POLLING === 'true' ? { usePolling: true, interval: 300 } : undefined,
    // Dominio publico do console (Cloudflare Tunnel local -> este servidor de dev, 30/11/2026): sem isso o
    // Vite recusa qualquer Host que nao seja localhost/IP (protecao padrao desde a v5). So afeta o dev
    // server; a imagem de producao (nginx.conf, server_name "_") ja aceita qualquer host.
    allowedHosts: ['trancabotadmin.funnyandplay.com.br'],
    // Mesmos cabecalhos do nginx.conf de producao, menos a CSP: o dev server injeta script inline
    // (preambulo do React Refresh/HMR), que "default-src 'self'" bloquearia. A CSP so vale na imagem.
    headers: {
      'X-Content-Type-Options': 'nosniff',
      'X-Frame-Options': 'DENY',
      'Referrer-Policy': 'no-referrer',
      // O Cloudflare guarda .css/.js e troca o "no-cache" do Vite por 4 horas de validade: a tela nova
      // aparecia com o estilo antigo. Com "no-store" ele nao guarda nada do dev server.
      'Cache-Control': 'no-store',
    },
    proxy: {
      // Como o "location /admin/" do nginx.conf: Host original preservado (changeOrigin false) e
      // X-Forwarded-For/-Proto (xfwd). Cookies e Set-Cookie passam sem reescrita.
      '/admin': {
        target: process.env.ADMIN_API_URL ?? 'http://localhost:8080',
        changeOrigin: false,
        xfwd: true,
      },
      // Pagina publica "Sair da lista" dos e-mails (Sec18.7); so o caminho exato.
      '^/sair(\\?|$)': {
        target: process.env.ADMIN_API_URL ?? 'http://localhost:8080',
        changeOrigin: false,
        xfwd: true,
      },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
  },
})
