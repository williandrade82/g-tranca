# syntax=docker/dockerfile:1
# Site publico (www.funnyandplay.com.br): paginas estaticas, sem build nem dependencia do monorepo Kotlin,
# igual ao admin-web (online/admin-web/Dockerfile) so que sem o estagio de build do npm/Vite.
#   docker build -t gtranca/site:dev online/site
FROM nginxinc/nginx-unprivileged:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY public/ /usr/share/nginx/html/
EXPOSE 8080
# 127.0.0.1, nao "localhost": mesma pegadinha do admin-web/Dockerfile (busybox wget prefere IPv6 pra
# "localhost" e o nginx so escuta IPv4).
HEALTHCHECK --interval=15s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/ || exit 1
