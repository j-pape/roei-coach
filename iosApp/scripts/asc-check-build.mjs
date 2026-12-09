// Controleert via de App Store Connect API of een geüploade build zichtbaar is en wat de verwerkingsstatus is.
// Gebruik: node asc-check-build.mjs <bundle-id> <buildnummer>; leest ASC_KEY_ID, ASC_ISSUER_ID en het pad naar de .p8 (ASC_KEY_PATH) uit de omgeving.
// Het token en de sleutel worden nooit afgedrukt. Wacht tot ca. 15 minuten; eindigt met 0 zodra de build gevonden is (in welke status ook), anders 1.
import crypto from 'node:crypto';
import fs from 'node:fs';

const [bundleId, buildNumber] = process.argv.slice(2);
const { ASC_KEY_ID, ASC_ISSUER_ID, ASC_KEY_PATH } = process.env;
if (!bundleId || !buildNumber || !ASC_KEY_ID || !ASC_ISSUER_ID || !ASC_KEY_PATH) { console.error('ontbrekende argumenten of omgevingsvariabelen'); process.exit(2); }

const b64 = (b) => Buffer.from(b).toString('base64url');
function token() {
  const header = b64(JSON.stringify({ alg: 'ES256', kid: ASC_KEY_ID, typ: 'JWT' }));
  const payload = b64(JSON.stringify({ iss: ASC_ISSUER_ID, exp: Math.floor(Date.now() / 1000) + 600, aud: 'appstoreconnect-v1' }));
  const sig = crypto.sign('sha256', Buffer.from(`${header}.${payload}`), { key: fs.readFileSync(ASC_KEY_PATH, 'utf8'), dsaEncoding: 'ieee-p1363' });
  return `${header}.${payload}.${b64(sig)}`;
}
async function api(path) {
  const r = await fetch(`https://api.appstoreconnect.apple.com${path}`, { headers: { Authorization: `Bearer ${token()}` } });
  if (!r.ok) throw new Error(`${path} gaf HTTP ${r.status}: ${(await r.text()).slice(0, 300)}`);
  return r.json();
}

const apps = await api(`/v1/apps?filter[bundleId]=${encodeURIComponent(bundleId)}`);
if (!apps.data.length) { console.error(`geen app met bundle-id ${bundleId} in App Store Connect`); process.exit(1); }
const appId = apps.data[0].id;
console.log(`app gevonden: ${apps.data[0].attributes.name}`);
for (let i = 0; i < 30; i++) {
  const builds = await api(`/v1/builds?filter[app]=${appId}&sort=-uploadedDate&limit=10`);
  const hit = builds.data.find((b) => b.attributes.version === buildNumber);
  if (hit) { console.log(`build ${buildNumber} gevonden: verwerking = ${hit.attributes.processingState}, verlopen = ${hit.attributes.expired}`); process.exit(0); }
  console.log(`build ${buildNumber} nog niet zichtbaar (poging ${i + 1}); laatste builds: ${builds.data.map((b) => b.attributes.version).join(', ') || 'geen'}`);
  await new Promise((r) => setTimeout(r, 30000));
}
process.exit(1);
