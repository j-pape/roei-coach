# Uitrol roei-coach.nl (runbook, uitgevoerd op 2026-12-01)

Statisch gegenereerde Nuxt-site. Productie heeft alleen Nginx en de bestaande Certbot op de Ubuntu-VPS nodig: geen Node, PHP,
database of Docker. Zelfde aanpak als `../jospape`: release-mappen, een `current`-symlink en terugdraaien in één stap.

**Status (2026-12-01):** uitgerold en live op https://roei-coach.nl. Release `20261201T2146Z` (`current` wijst ernaar), certificaat voor `roei-coach.nl` + `www.roei-coach.nl`
(Let's Encrypt, geldig tot 2027-03-01, Certbot vernieuwt automatisch), HTTPS-vhost (`nginx-https.conf`) en deploy-hook geïnstalleerd, `certbot renew --cert-name roei-coach.nl --dry-run` geslaagd.
Controles na de uitrol geslaagd: 200 op `/`, `/privacy/`, `/analyse/`, `/hulp/`, `/schermafbeeldingen/`, favicon, lettertype, MediaPipe-wasm (`application/wasm`) en `.task`; CSP aanwezig; http naar https en www naar apex geven 301; onbekend pad 404;
linkcheck tegen productie OK; Playwright (desktop + mobiel) tegen productie, inclusief de J06-analyse (800 beelden, 11 halen). De andere sites op de VPS reageerden vóór en na identiek.
Afwijkingen: (1) de DNS had eerst een verkeerd A- en AAAA-adres; certbot is pas gedraaid na correctie (A en AAAA wijzen nu naar de VPS). (2) `deploy.sh` kent geen sleuteloptie; het is gedraaid met `ssh`/`scp`-wrappers die een tijdelijke ssh-config (`-F`) gebruiken, niets permanent in `~/.ssh/config`. (3) De eerste en de echte run vielen in dezelfde minuut en delen dus dit release-ID. (4) De Playwright-run tegen productie gebruikte `--host-resolver-rules` omdat de lokale resolver nog het oude adres cachede.

## Voor publicatie (blokkerend)

1. [x] **Mensen in de schermafbeeldingen:** gedaan. De coach gaf toestemming om te publiceren onder de voorwaarde dat alle hoofden onherkenbaar zijn; die zijn geblurd in `public/screenshots/*.webp` (en in de Play Store-schermafbeeldingen). De ruwe originelen staan niet in de repo.
2. [x] **Contactadres:** gedaan. Naam en adres (Jos Pape, `contactEmail` in `i18n/site.ts`) staan op de privacyverklaring, als mailto-link, en nergens anders op de site.
3. [ ] **Privacyverklaring** nagelopen tegen de app die in de Play Store komt (machtigingen, versie, datum in `i18n/site.ts`). Bijgewerkt op 2026-12-13 voor ook de iPhone-app (App Store); opnieuw uitrollen voor de App Store-indiening.
4. [ ] Play Store-URL ingevuld (`playStoreUrl`) zodra die bestaat; tot dan blijft de knop "binnenkort".
5. [ ] DNS van `roei-coach.nl` (A, optioneel AAAA) wijst naar de VPS en `www` is een CNAME naar de apex. Dat doet de coach zelf.

## Analysepagina: extra bestanden en Nginx-wijziging

`/analyse/` draait volledig in de browser en heeft op de server alleen statische bestanden nodig. Een release is daardoor ca. 25 MB groter:
`analyse/mediapipe/vision_wasm_internal.wasm` (14,7 MB), `vision_wasm_internal.js` (0,3 MB) en `pose_landmarker_heavy.task` (30,7 MB, Apache 2.0; de bezoeker bevestigt de download eerst in de analysepagina). Het deploy-archief wordt ca. 36 MB (de WASM comprimeert goed, het model niet).
De bestanden worden bij het bouwen klaargezet (`scripts/fetch-mediapipe.mjs`: WASM uit het npm-pakket, model van Google-opslag met SHA-256-controle); de build heeft dus internet nodig, de server niet.
Met `KEEP_RELEASES=5` kost dat ca. 125 MB schijfruimte.

**De Nginx-config moet eenmalig opnieuw geïnstalleerd worden** (de config verandert normaal niet bij een uitrol, maar nu wel): `deploy/nginx-https.conf` heeft een aangepaste CSP
(`'wasm-unsafe-eval'` voor script-src, `media-src 'self' blob:`, `worker-src 'self' blob:`), `application/wasm` in `gzip_types` en een `location ^~ /analyse/mediapipe/` met een dag cache (zonder `immutable`: vaste bestandsnamen).
Zonder de nieuwe CSP start de analyse niet (WASM wordt geblokkeerd) en speelt de lokale video niet af. Daarna:

```sh
install -m 0644 nginx-https.conf /etc/nginx/sites-available/roei-coach
nginx -t && systemctl reload nginx
```

Controle: `curl -sI https://roei-coach.nl/analyse/mediapipe/vision_wasm_internal.wasm` geeft `200`, `Content-Type: application/wasm` en `Cache-Control`. De CSP laat nog steeds geen externe bronnen toe.

## Bezoekcijfers (accesslog)

De HTTPS-vhost voor `roei-coach.nl` schrijft naar `/var/log/nginx/roei-coach.access.log` in het formaat `anon` (hostnaam en ingekort IP-adres). Dat formaat staat niet in deze repo maar op de VPS in `/etc/nginx/conf.d/stats-logformat.conf`; zonder dat bestand faalt `nginx -t`. De omleidingsblokken (http en `www`) houden het standaardlog. Logrotate bewaart de logs ongeveer twee weken (dagelijks, 14 stuks).

GoAccess en de weekmail gebruiken op de VPS een vaste lijst met sites (`/usr/local/bin/goaccess-stats-update` en `/usr/local/bin/weekly-summary`). Alleen het log aanzetten is dus niet genoeg: `roei-coach` moet ook in beide lijsten staan. GoAccess bewaart de cijfers 400 dagen.

**Volgorde:** eerst de site uitrollen, zodat de privacyverklaring de bezoekcijfers noemt, en daarna pas de Nginx-config installeren. `deploy.sh` installeert de config niet. Als root op de VPS, met `nginx-https.conf` uit `deploy/` in de huidige map:

```sh
cp /etc/nginx/sites-available/roei-coach /root/roei-coach.nginx.bak
install -m 0644 nginx-https.conf /etc/nginx/sites-available/roei-coach
nginx -t && systemctl reload nginx
```

Terugdraaien van alleen de config: `install -m 0644 /root/roei-coach.nginx.bak /etc/nginx/sites-available/roei-coach && nginx -t && systemctl reload nginx`.

## Volgorde bij het donatieblok

Google Play verbiedt app-links naar pagina's die uiteindelijk naar een donatie- of betaalmethode leiden, en de apps openen `/privacy/`. Rol daarom in twee stappen uit:

1. Eerst alleen de kale privacypagina (branch `website/bare-privacy-page`) mergen en uitrollen.
2. Controleer live dat `https://roei-coach.nl/privacy` (zo opent de app hem) geen menu, voettekst of andere link heeft dan het contactadres. Bijvoorbeeld: `curl -sL https://roei-coach.nl/privacy | grep -o '<a [^>]*>'` geeft alleen de `mailto:`-link.
3. Pas daarna de branch met het donatieblok (`website/donation-block`) mergen en uitrollen, en alleen met akkoord van Jos.

Rol je later terug, ga dan niet terug naar een release van vóór de kale privacypagina zolang het donatieblok live kan staan.

## Indeling op de VPS

```
/var/www/roei-coach/
  releases/<tijdstempel>/     elke uitrol is een volledige map (root:www-data, bestanden 0644, mappen 0755)
  current -> releases/<...>   symlink, atomair omgezet
  acme/                       webroot voor de ACME-controle van Certbot
```

Nginx (`deploy/nginx-https.conf`) gebruikt `root /var/www/roei-coach/current`. De config verandert niet bij een uitrol of terugdraaien.

## Eenmalige installatie (als root op de VPS)

Vooraf: bekijk de bestaande sites (`ls /etc/nginx/sites-enabled`, `nginx -t`, `certbot certificates`) en raak ze niet aan.

```sh
mkdir -p /var/www/roei-coach/releases /var/www/roei-coach/acme
chown -R root:www-data /var/www/roei-coach && chmod 0755 /var/www/roei-coach /var/www/roei-coach/*

# 1. Tijdelijke HTTP-vhost voor de ACME-controle
install -m 0644 nginx-http.conf /etc/nginx/sites-available/roei-coach
ln -s /etc/nginx/sites-available/roei-coach /etc/nginx/sites-enabled/roei-coach
nginx -t && systemctl reload nginx

# 2. Certificaat (webroot, bestaand Certbot-account), alleen voor deze twee namen
certbot certonly --webroot -w /var/www/roei-coach/acme -d roei-coach.nl -d www.roei-coach.nl

# 3. Eerste release uitrollen (zie hieronder), daarna de HTTPS-vhost activeren
install -m 0644 nginx-https.conf /etc/nginx/sites-available/roei-coach
nginx -t && systemctl reload nginx

# 4. Deploy-hook: Nginx alleen herladen als dit certificaat is vernieuwd
install -m 0755 20-roei-coach-nginx-reload /etc/letsencrypt/renewal-hooks/deploy/20-roei-coach-nginx-reload
certbot renew --cert-name roei-coach.nl --dry-run
```

`nginx-http.conf`, `nginx-https.conf` en de hook staan in `deploy/`. Gebruik `reload`, nooit `restart`. Mislukt `nginx -t`, herlaad dan niet.

## Een release uitrollen

Lokaal, in `website/`. Het script doet standaard een **droogloop**: het toont alle stappen en verstuurt niets.

```sh
sh deploy/deploy.sh                      # droogloop (standaard)
BUILD_IN_DRYRUN=1 sh deploy/deploy.sh    # droogloop met echte build en archief, nog steeds niets versturen
DEPLOY_HOST=<gebruiker>@<vps> sh deploy/deploy.sh --execute --yes   # echt uitrollen (pas na go-ahead)
```

Het script: bouwt in Docker (`docker compose --profile build run --rm build`, uitvoer `.output/public`), maakt een tar.gz met SHA-256,
kopieert dat naar de VPS, controleert de checksum, pakt uit in `releases/<tijdstempel>`, zet rechten, controleert dat `index.html`
bestaat, zet `current` atomair om (`ln -sfn` + `mv -T`) en ruimt op tot de laatste 5 releases (`KEEP_RELEASES`).

## Controle na de uitrol

```sh
curl -sI https://roei-coach.nl/            | head -1    # 200
curl -sI https://roei-coach.nl/privacy/    | head -1    # 200
curl -sI https://roei-coach.nl/analyse/    | head -1    # 200
curl -sI https://roei-coach.nl/analyse/mediapipe/pose_landmarker_heavy.task | head -1   # 200
curl -sI http://roei-coach.nl/             | head -3    # 301 naar https://roei-coach.nl/
curl -sI https://www.roei-coach.nl/        | head -3    # 301 naar de apex
curl -sI https://roei-coach.nl/bestaat-niet | head -1   # 404
```

Controleer ook: `ls -l /var/www/roei-coach/current`, `nginx -t`, de andere sites ongewijzigd, en lokaal `BASE_URL=https://roei-coach.nl node scripts/check-links.mjs`.

## Terugdraaien (één stap)

```sh
DEPLOY_HOST=<gebruiker>@<vps> sh deploy/deploy.sh --rollback --execute --yes
```

Dat zet `current` terug naar de vorige release. Of handmatig op de VPS:

```sh
cd /var/www/roei-coach/releases && ls -1    # kies de vorige
ln -sfn /var/www/roei-coach/releases/<vorige> /var/www/roei-coach/current.new && mv -T /var/www/roei-coach/current.new /var/www/roei-coach/current
```

Nginx-config, certificaat en hook worden bij terugdraaien niet aangeraakt. `--rollback` zonder `--execute` is een droogloop.

## Volledig terugtrekken

`rm /etc/nginx/sites-enabled/roei-coach && nginx -t && systemctl reload nginx`. Laat het certificaat, de releases en de back-ups staan.

## Lokaal testen vóór uitrol

```sh
docker compose up -d --build --wait site          # http://127.0.0.1:5175
BASE_URL=http://site docker compose --profile qa run --build --rm qa                          # Playwright (desktop + mobiel)
BASE_URL=http://site docker compose --profile qa run --rm qa node scripts/check-links.mjs     # linkcheck
```
