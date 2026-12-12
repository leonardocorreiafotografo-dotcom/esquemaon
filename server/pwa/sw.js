// Guarda só a casca do app (para abrir rápido e instalar). Nada de /v1 (posições, fotos) fica guardado aqui.
const V = 'eo-pwa-32';
const SHELL = ['./', 'face.js', 'facefinder.bin', 'demo.html', 'manifest.webmanifest', 'icon-192.png', 'icon-512.png', 'logo.png'];
self.addEventListener('install', (e) => { e.waitUntil(caches.open(V).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener('activate', (e) => { e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== V).map((k) => caches.delete(k)))).then(() => self.clients.claim())); });
self.addEventListener('fetch', (e) => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin || !u.pathname.startsWith('/app/')) return;
  e.respondWith(fetch(e.request).then((r) => { if (r.ok) { const c = r.clone(); caches.open(V).then((ch) => ch.put(e.request, c)); } return r; }).catch(() => caches.match(e.request).then((m) => m || caches.match('./'))));
});

// Avisos com a tela apagada (Web Push). O conteúdo cifrado traz só o TIPO; o texto é montado aqui, no aparelho.
const TXT = {
  int: ['Alguém quer te conhecer 💜', 'Abra o EsquemaOn para ver.'], esq: ['Deu esquema! 💜', 'Abra o EsquemaOn para continuar.'], msg: ['Nova mensagem', 'Seu esquema escreveu para você.'],
  apr: ['Um amigo(a) quer te apresentar alguém', 'Abra o EsquemaOn para autorizar.'], gpend: ['Pedido para entrar no seu grupo', 'Abra o EsquemaOn para decidir.'], sai: ['Te chamaram para sair 🚪', 'Abra o EsquemaOn para responder.'], saia: ['Aceitaram seu convite ✅', 'Abra o EsquemaOn para ver.'], gconv: ['Te chamaram para um grupo 👯', 'Abra o EsquemaOn para responder.'],
  ap: ['Aproximação ligada 📍', 'A linha apareceu no mapa.'], amigo: ['Novo amigo(a)', 'Um convite seu foi aceito.'],
};
self.addEventListener('push', (e) => {
  let k = 'int'; try { k = (e.data && e.data.json().k) || 'int'; } catch (_) { }
  const t = TXT[k] || TXT.int;
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((cs) => {
    if (cs.some((c) => c.visibilityState === 'visible')) return;            // o app está aberto na tela: ele mesmo avisa
    return self.registration.showNotification(t[0], { body: t[1], tag: k, renotify: true, icon: 'icon-192.png', badge: 'icon-192.png', vibrate: [120, 60, 120], data: { url: './' } });
  }));
});
self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((cs) => { const c = cs.find((x) => x.url.includes('/app/')); return c ? c.focus() : self.clients.openWindow('./'); }));
});
