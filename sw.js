const VERSION = 'kp-v16';
const CORE_CACHE = `${VERSION}-core`;
const RUNTIME_CACHE = `${VERSION}-runtime`;

// Malo i kritično - MORA uspjeti, inače app ne radi offline uopšte.
// core.addAll() je sve-ili-ništa, zato ovdje idu samo mali fajlovi
// (brzi su, pa je rizik od prekida na slabom signalu minimalan).
const CORE_ASSETS = [
  './',
  './index.html',
  './manifest.json',
  './icons/icon.svg',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './icons/icon-maskable-512.png',
  './icons/icon-apple-180.png',
];

// Veliko i korisno, ali ne smije blokirati core - jsPDF je 400+ KB, pa na
// slabom terenskom signalu prekid baš NJEGOVOG preuzimanja ne smije srušiti
// kompletnu instalaciju (core.addAll bio bi sve-ili-ništa da je ovdje).
// Dohvata se pojedinačno; ako padne sad, runtime fetch handler će ga
// uhvatiti čim prvi put uspije (npr. kad ga exportPDF zatraži).
const VAZNI_ASSETS = [
  './vendor/jspdf.umd.min.js',
  './vendor/fonts-bs.js',
  './vendor/jszip.min.js',
  './vendor/fonts/barlow-latin-500-normal.woff2',
  './vendor/fonts/barlow-latin-ext-500-normal.woff2',
  './vendor/fonts/barlow-latin-700-normal.woff2',
  './vendor/fonts/barlow-latin-ext-700-normal.woff2',
  './vendor/fonts/barlow-condensed-latin-600-normal.woff2',
  './vendor/fonts/barlow-condensed-latin-ext-600-normal.woff2',
];

// Opcioni resursi: ako ne prođu, instalacija ne smije pasti
// (inače aplikacija uopšte ne bi radila offline).
const OPTIONAL_ASSETS = [
  './icons/screenshot-narrow.png',
  './icons/screenshot-wide.png',
];

const NAV_TIMEOUT_MS = 3000;

async function kesirajPojedinacno(cache, urls) {
  await Promise.allSettled(urls.map(async url => {
    const res = await fetch(url);
    if (res.ok) await cache.put(url, res);
  }));
}

self.addEventListener('install', event => {
  event.waitUntil((async () => {
    const core = await caches.open(CORE_CACHE);
    await core.addAll(CORE_ASSETS);
    const runtime = await caches.open(RUNTIME_CACHE);
    await kesirajPojedinacno(runtime, VAZNI_ASSETS);
    await kesirajPojedinacno(runtime, OPTIONAL_ASSETS);
    // Prvu instalaciju aktiviraj odmah; ažuriranja čekaju potvrdu korisnika (SKIP_WAITING).
    if (!self.registration.active) await self.skipWaiting();
  })());
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    // Domena je zajednička za više aplikacija: briše se samo vlastiti keš.
    const keep = new Set([CORE_CACHE, RUNTIME_CACHE]);
    const keys = await caches.keys();
    await Promise.all(keys.filter(k => k.startsWith('kp-v') && !keep.has(k)).map(k => caches.delete(k)));
    if (self.registration.navigationPreload) await self.registration.navigationPreload.enable();
    await self.clients.claim();
  })());
});

self.addEventListener('message', event => {
  if (event.data && event.data.type === 'SKIP_WAITING') self.skipWaiting();
});

function timeout(ms) {
  return new Promise((_, reject) => setTimeout(() => reject(new Error('timeout')), ms));
}

// HTML: network-first (svježa verzija kad ima signala), uz timeout jer je na terenu
// signal često "tu, ali ne radi" – tada brzo padamo na keš.
async function handleNavigation(event) {
  const cache = await caches.open(CORE_CACHE);
  try {
    const network = (async () => (await event.preloadResponse) || fetch(event.request))();
    const res = await Promise.race([network, timeout(NAV_TIMEOUT_MS)]);
    if (res && res.ok) {
      cache.put('./index.html', res.clone());
      return res;
    }
    throw new Error('bad response');
  } catch (err) {
    return (await cache.match('./index.html')) || (await cache.match('./')) ||
      new Response('<h1>Offline</h1><p>Aplikacija još nije sačuvana na uređaju.</p>',
        { status: 503, headers: { 'Content-Type': 'text/html; charset=utf-8' } });
  }
}

// Ostalo: stale-while-revalidate – odmah iz keša, osvježi u pozadini.
async function handleAsset(event) {
  const cached = await caches.match(event.request);
  const network = fetch(event.request).then(async res => {
    if (res && (res.ok || res.type === 'opaque')) {
      const cache = await caches.open(RUNTIME_CACHE);
      await cache.put(event.request, res.clone());
    }
    return res;
  }).catch(() => null);

  if (cached) {
    event.waitUntil(network);
    return cached;
  }
  const res = await network;
  return res || new Response('', { status: 504, statusText: 'Offline' });
}

self.addEventListener('fetch', event => {
  const { request } = event;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (url.protocol !== 'http:' && url.protocol !== 'https:') return;

  // APK (~5 MB) se uvijek preuzima sa mreže i ne ide u keš.
  if (url.pathname.endsWith('.apk')) return;

  if (request.mode === 'navigate') {
    // handleNavigation snima odgovor kao index.html, pa smije obraditi samo samu aplikaciju.
    const korijen = new URL('./', self.registration.scope).pathname;
    if (url.pathname !== korijen && url.pathname !== korijen + 'index.html') return;
    event.respondWith(handleNavigation(event));
    return;
  }
  event.respondWith(handleAsset(event));
});
