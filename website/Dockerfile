# Bouwt de statische site (nuxt generate) en serveert hem met nginx. Zelfde aanpak als jospape, met één image voor lokaal gebruik.
# Buildcontext = de repo-root (zie compose.yaml): de analysepagina hergebruikt de analysecode uit ../lab/src (alias @lab), zonder kopie.
FROM node:24-alpine AS build
WORKDIR /app/website
COPY website/package.json website/package-lock.json* ./
RUN npm ci
# MediaPipe-WASM (uit het npm-pakket) en het pose-model (download, SHA-256 gecontroleerd) in een eigen laag, zodat code-wijzigingen niet opnieuw downloaden.
COPY website/scripts/fetch-mediapipe.mjs scripts/fetch-mediapipe.mjs
RUN node scripts/fetch-mediapipe.mjs
COPY website/ ./
COPY lab/src /app/lab/src
RUN npm run generate

FROM nginx:1.28-alpine
COPY website/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/website/.output/public /usr/share/nginx/html
HEALTHCHECK --interval=5s --timeout=3s --retries=10 CMD wget -q --spider http://127.0.0.1/ || exit 1
