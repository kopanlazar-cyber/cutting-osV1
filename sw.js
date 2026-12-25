// Κρατά την εφαρμογή διαθέσιμη χωρίς ίντερνετ. Δεν αγγίζει τις καταγραφές.
const CACHE = 'cutting-os-0d8a242c75', FILES = ['./', 'manifest.json', 'icon-192.png', 'icon-512.png'];
self.addEventListener('install', e => e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES.map(f => new Request(f, {cache:'reload'})))).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('cutting-os-') && k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())));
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
