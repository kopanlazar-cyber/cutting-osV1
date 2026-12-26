// Κρατά την εφαρμογή διαθέσιμη χωρίς ίντερνετ. Δεν αγγίζει τις καταγραφές.
const CACHE = 'cutting-os-4.5', FILES = ['./', 'manifest.json', 'icon-192.png', 'icon-512.png'];
self.addEventListener('install', e => e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES.map(f => new Request(f, {cache:'reload'})))).then(() => self.skipWaiting())));
// Οι εκδόσεις 1 και 4 δεν ανανεώνονται μόνες τους, οπότε τις ανανεώνει αυτό το αρχείο. Χωρίς await στο navigate: περιμένει να τελειώσει το activate.
const LEGACY = ['cutting-os-0d8a242c75', 'cutting-os-3e573f89f1'];
self.addEventListener('activate', e => e.waitUntil((async () => {
  const ks = await caches.keys(), legacy = ks.some(k => LEGACY.includes(k));
  await Promise.all(ks.filter(k => k.startsWith('cutting-os-') && k !== CACHE).map(k => caches.delete(k)));
  await self.clients.claim();
  if (legacy) for (const c of await self.clients.matchAll({type:'window'})) c.navigate(c.url).catch(() => {});
})()));
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url); if (e.request.method !== 'GET' || u.origin !== location.origin) return;
  if (e.request.mode === 'navigate') { // πρώτα η νέα έκδοση, αλλιώς η αποθηκευμένη μετά από 3 δευτ.
    e.respondWith((async () => {
      const c = await caches.open(CACHE), old = await c.match('./'), net = fetch(e.request, {cache:'no-cache'}).then(async r => { if (r.ok) await c.put('./', r.clone()); return r.ok || !old ? r : old; });
      if (!old) return net; e.waitUntil(net.catch(() => {}));
      return Promise.race([net.catch(() => old), new Promise(r => setTimeout(() => r(old), 3000))]);
    })()); return;
  }
  e.respondWith(caches.match(e.request, {ignoreSearch:true}).then(r => r || fetch(e.request)));
});
