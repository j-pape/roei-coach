# Bouwt de statische site (nuxt generate) en serveert hem met nginx. Zelfde aanpak als jospape, met één image voor lokaal gebruik.
FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json* ./
RUN npm ci
COPY . .
RUN npm run generate

FROM nginx:1.28-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/.output/public /usr/share/nginx/html
HEALTHCHECK --interval=5s --timeout=3s --retries=10 CMD wget -q --spider http://127.0.0.1/ || exit 1
