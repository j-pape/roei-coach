// Uses the App Store Connect API to check whether an uploaded build is visible and what its processing status is.
// Usage: node asc-check-build.mjs <bundle-id> <build-number>; reads ASC_KEY_ID, ASC_ISSUER_ID and the path to the .p8 (ASC_KEY_PATH) from the environment.
// The token and the key are never printed. Waits up to about 15 minutes; exits 0 as soon as the build is found (in any status), otherwise 1.
import crypto from 'node:crypto';
import fs from 'node:fs';

const [bundleId, buildNumber] = process.argv.slice(2);
const { ASC_KEY_ID, ASC_ISSUER_ID, ASC_KEY_PATH } = process.env;
if (!bundleId || !buildNumber || !ASC_KEY_ID || !ASC_ISSUER_ID || !ASC_KEY_PATH) { console.error('missing arguments or environment variables'); process.exit(2); }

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
if (!apps.data.length) { console.error(`no app with bundle id ${bundleId} in App Store Connect`); process.exit(1); }
const appId = apps.data[0].id;
console.log(`app gevonden: ${apps.data[0].attributes.name}`);
for (let i = 0; i < 30; i++) {
  const builds = await api(`/v1/builds?filter[app]=${appId}&sort=-uploadedDate&limit=10`);
  const hit = builds.data.find((b) => b.attributes.version === buildNumber);
  if (hit) { console.log(`build ${buildNumber} gevonden: verwerking = ${hit.attributes.processingState}, verlopen = ${hit.attributes.expired}`); process.exit(0); }
  console.log(`build ${buildNumber} not visible yet (attempt ${i + 1}); latest builds: ${builds.data.map((b) => b.attributes.version).join(', ') || 'none'}`);
  await new Promise((r) => setTimeout(r, 30000));
}
process.exit(1);
