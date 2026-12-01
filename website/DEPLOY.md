# Uitrol roei-coach.nl (runbook, nog NIET uitgevoerd)

Statisch gegenereerde Nuxt-site. Productie heeft alleen Nginx en de bestaande Certbot op de Ubuntu-VPS nodig: geen Node, PHP,
database of Docker. Zelfde aanpak als `../jospape`: release-mappen, een `current`-symlink en terugdraaien in één stap.

**Status:** voorbereid, niet uitgerold. Er is geen verbinding met een server gemaakt, geen SSH gebruikt en geen DNS aangeraakt.
Pas uitvoeren na de go-ahead van de coach en nadat de punten onder "Voor publicatie" zijn afgehandeld.

## Voor publicatie (blokkerend)

1. **Toestemming voor de mensen in de schermafbeeldingen** bevestigd door de coach (zie `README.md`, TODO). Zo niet: beelden vervangen.
2. **Contactadres** ingevuld in `i18n/site.ts` (`contactEmail`). Het staat bewust niet in de repo; vul het lokaal in vóór het bouwen.
3. **Privacyverklaring** nagelopen tegen de app die in de Play Store komt (machtigingen, versie, datum in `i18n/site.ts`).
4. Play Store-URL ingevuld (`playStoreUrl`) zodra die bestaat; tot dan blijft de knop "binnenkort".
5. DNS van `roei-coach.nl` (A, optioneel AAAA) wijst naar de VPS en `www` is een CNAME naar de apex. Dat doet de coach zelf.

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
