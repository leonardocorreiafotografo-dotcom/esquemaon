'use strict';
/*
 * Repasse do EsquemaOn: leva pacotes JÁ CIFRADOS de um aparelho a outro. Não lê nada, não guarda nada em disco,
 * não registra conteúdo. Só conhece o apelido interno da noite (8 hex) e a ordem de chegada.
 *   GET  /v1/stream?p=<apelido>&t=<segredo>      fluxo de eventos (SSE): cada "data:" é um pacote em base64
 *   POST /v1/send?to=<apelido>&p=<eu>&t=<segredo> corpo = bytes do pacote (até 24 KB)
 *   POST /v1/here?p&t&id&s=reg|in|going|out[&lat&lng&n]  presença anônima num lugar (reg cria/renova o lugar)
 *     (in/going num lugar que não existe: com &la=&lo= cria um ponto da comunidade de ~110 m)
 *   GET  /v1/places?lat&lng&r=<km>                       lugares perto com contagem (sem nenhuma identificação)
 *   GET  /health
 */
const http = require('http');
const crypto = require('crypto');

const PORT = parseInt(process.env.PORT || '8787', 10);
const HOST = process.env.HOST || '127.0.0.1';
const MAX_BODY = 24 * 1024;
const QUEUE_TTL_MS = 90_000;
const QUEUE_MAX_PER = 40;
const QUEUE_MAX_TOTAL = 5000;
const OWNER_TTL_MS = 24 * 3600_000;
const RATE_WINDOW_MS = 10_000;
const RATE_MAX = 60;

const places = new Map();    // id -> { n, lat, lng, at, who: Map(apelido -> { s, at }) }
const whereIs = new Map();   // apelido -> id do lugar
const IN_TTL_MS = 4 * 60_000, GO_TTL_MS = 60 * 60_000, PLACE_TTL_MS = 24 * 3600_000, MAX_PLACES = 2000;
const PLACE_ID = /^[0-9a-f]{12}$/;
const ipRate = new Map();
const clients = new Map();   // apelido -> { res, th }
const owners = new Map();    // apelido -> { th, at }
const queues = new Map();    // apelido -> [{ d, at }]
const rate = new Map();      // apelido -> { n, t }
let queued = 0;
const stats = { sent: 0, queued: 0, dropped: 0, streams: 0 };

const PSEUDO = /^[0-9a-f]{8}$/;
const th = (t) => crypto.createHash('sha256').update(t).digest('hex');

function bad(res, code, msg) { res.writeHead(code, { 'content-type': 'text/plain' }); res.end(msg || ''); }

function tokenOk(p, t) {
  if (!PSEUDO.test(p || '') || !t || t.length < 16 || t.length > 80) return null;
  return th(t);
}

function bind(p, hash) {
  const o = owners.get(p);
  const now = Date.now();
  if (o && now - o.at < OWNER_TTL_MS && o.th !== hash) return false;     // outro aparelho já usa este apelido
  owners.set(p, { th: hash, at: o && o.th === hash ? o.at : now });
  return true;
}

function limited(p) {
  const now = Date.now();
  const r = rate.get(p);
  if (!r || now - r.t > RATE_WINDOW_MS) { rate.set(p, { n: 1, t: now }); return false; }
  r.n++;
  return r.n > RATE_MAX;
}

function push(to, d) {
  const c = clients.get(to);
  if (c) { try { c.res.write('data: ' + d + '\n\n'); stats.sent++; return true; } catch (_) { clients.delete(to); } }
  if (queued >= QUEUE_MAX_TOTAL) { stats.dropped++; return false; }
  let q = queues.get(to);
  if (!q) { q = []; queues.set(to, q); }
  if (q.length >= QUEUE_MAX_PER) { q.shift(); queued--; }
  q.push({ d, at: Date.now() }); queued++; stats.queued++;
  return false;
}

const CELL = /^-?\d{1,3}\.\d{3}$/;
const cellId = (la, lo) => crypto.createHash('sha256').update(`EOCELL|${la}|${lo}`).digest('hex').slice(0, 12);

function setPresence(id, p, s) {
  const old = whereIs.get(p);
  if (old && old !== id) { const o = places.get(old); if (o) o.who.delete(p); whereIs.delete(p); }
  const pl = places.get(id);
  if (!pl) return false;
  if (s === 'out') { pl.who.delete(p); whereIs.delete(p); return true; }
  pl.who.set(p, { s, at: Date.now() }); whereIs.set(p, id);
  if (pl.c) pl.at = Date.now();
  return true;
}

function counts(pl, now) {
  let i = 0, g = 0;
  for (const [p, w] of pl.who) {
    if (now - w.at > (w.s === 'in' ? IN_TTL_MS : GO_TTL_MS)) { pl.who.delete(p); if (whereIs.get(p) === pl.id) whereIs.delete(p); continue; }
    if (w.s === 'in') i++; else g++;
  }
  return { i, g };
}

function km(a, b, c, d) {
  const r = Math.PI / 180, x = (c - a) * r, y = (d - b) * r * Math.cos(((a + c) / 2) * r);
  return Math.sqrt(x * x + y * y) * 6371;
}

function ipLimited(req) {
  const ip = String(req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').split(',')[0].trim();
  const now = Date.now(); const r = ipRate.get(ip);
  if (!r || now - r.t > 60_000) { ipRate.set(ip, { n: 1, t: now }); return false; }
  return ++r.n > 40;
}

const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');

  if (req.method === 'POST' && u.pathname === '/v1/here') {
    const p = u.searchParams.get('p'); const h = tokenOk(p, u.searchParams.get('t'));
    const id = u.searchParams.get('id'); const s = u.searchParams.get('s');
    if (!h || !PLACE_ID.test(id || '') || !['reg', 'in', 'going', 'out'].includes(s)) return bad(res, 400, 'parametros');
    if (!bind(p, h)) return bad(res, 403, 'apelido em uso');
    if (limited(p)) return bad(res, 429, 'devagar');
    if (s === 'reg') {
      const lat = parseFloat(u.searchParams.get('lat')), lng = parseFloat(u.searchParams.get('lng'));
      const n = (u.searchParams.get('n') || '').trim().slice(0, 40);
      if (!(lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180) || !n) return bad(res, 400, 'lugar');
      let pl = places.get(id);
      if (!pl) {
        if (places.size >= MAX_PLACES) return bad(res, 503, 'cheio');
        pl = { id, who: new Map() }; places.set(id, pl);
      }
      pl.n = n; pl.lat = Math.round(lat * 1e5) / 1e5; pl.lng = Math.round(lng * 1e5) / 1e5; pl.at = Date.now();
      res.writeHead(204); return res.end();
    }
    if ((s === 'in' || s === 'going') && !places.has(id)) {
      // ponto da comunidade: célula de ~110 m criada por quem está lá ou está indo; só aparece com 2+ pessoas
      const la = u.searchParams.get('la'), lo = u.searchParams.get('lo');
      if (!CELL.test(la || '') || !CELL.test(lo || '')) return bad(res, 404, 'lugar');
      const lat = parseFloat(la), lng = parseFloat(lo);
      if (!(lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180) || id !== cellId(la, lo)) return bad(res, 400, 'id');
      if (places.size >= MAX_PLACES) return bad(res, 503, 'cheio');
      places.set(id, { id, n: 'Ponto', lat, lng, at: Date.now(), c: true, who: new Map() });
    }
    if (!setPresence(id, p, s)) return bad(res, 404, 'lugar');
    res.writeHead(204); return res.end();
  }

  if (req.method === 'GET' && u.pathname === '/v1/places') {
    if (ipLimited(req)) return bad(res, 429, 'devagar');
    const lat = parseFloat(u.searchParams.get('lat')), lng = parseFloat(u.searchParams.get('lng'));
    const r = Math.min(parseFloat(u.searchParams.get('r') || '30') || 30, 100);
    if (!(lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180)) return bad(res, 400, 'parametros');
    const now = Date.now(); const out = [];
    for (const [id, pl] of places) {
      if (now - pl.at > PLACE_TTL_MS) { places.delete(id); continue; }
      if (km(lat, lng, pl.lat, pl.lng) > r) continue;
      const c = counts(pl, now);
      if (pl.c && c.i + c.g < 2) continue;                       // ninguém aparece sozinho no mapa
      out.push({ id, n: pl.n, lat: pl.lat, lng: pl.lng, in: c.i, go: c.g });
    }
    res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'no-store' });
    return res.end(JSON.stringify(out));
  }

  if (req.method === 'GET' && u.pathname === '/health') return bad(res, 200, 'ok');

  if (req.method === 'GET' && u.pathname === '/v1/stream') {
    const p = u.searchParams.get('p'); const h = tokenOk(p, u.searchParams.get('t'));
    if (!h) return bad(res, 400, 'parametros');
    if (!bind(p, h)) return bad(res, 403, 'apelido em uso');
    const old = clients.get(p);
    if (old) { try { old.res.end(); } catch (_) { } }
    res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache, no-transform', connection: 'keep-alive', 'x-accel-buffering': 'no' });
    res.write(':ok\n\n');
    const me = { res, th: h };
    clients.set(p, me); stats.streams++;
    const q = queues.get(p);
    if (q) { const now = Date.now(); for (const m of q) if (now - m.at < QUEUE_TTL_MS) res.write('data: ' + m.d + '\n\n'); queued -= q.length; queues.delete(p); }
    req.on('close', () => { if (clients.get(p) === me) clients.delete(p); });
    return;
  }

  if (req.method === 'POST' && u.pathname === '/v1/send') {
    const to = u.searchParams.get('to'); const p = u.searchParams.get('p'); const h = tokenOk(p, u.searchParams.get('t'));
    if (!h || !PSEUDO.test(to || '')) return bad(res, 400, 'parametros');
    const o = owners.get(p);
    if (!o || o.th !== h) return bad(res, 403, 'sem registro');
    if (limited(p)) return bad(res, 429, 'devagar');
    const chunks = []; let n = 0; let dead = false;
    req.on('data', (c) => { n += c.length; if (n > MAX_BODY) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
    req.on('end', () => {
      if (dead) return;
      if (n < 8) return bad(res, 400, 'vazio');
      const delivered = push(to, Buffer.concat(chunks).toString('base64'));
      res.writeHead(204, { 'x-delivered': delivered ? '1' : '0' }); res.end();
    });
    return;
  }
  bad(res, 404, 'nao');
});

setInterval(() => {                                // bate-coração e limpeza
  for (const [p, c] of clients) { try { c.res.write(':hb\n\n'); } catch (_) { clients.delete(p); } }
  const now = Date.now();
  for (const [p, q] of queues) {
    const keep = q.filter((m) => now - m.at < QUEUE_TTL_MS);
    queued -= q.length - keep.length;
    if (keep.length) queues.set(p, keep); else queues.delete(p);
  }
  for (const [id, pl] of places) if (pl.c && counts(pl, now).i + counts(pl, now).g === 0 && now - pl.at > 3600_000) places.delete(id);
  for (const [p, o] of owners) if (now - o.at > OWNER_TTL_MS) owners.delete(p);
  for (const [p, r] of rate) if (now - r.t > RATE_WINDOW_MS) rate.delete(p);
  for (const [k, r] of ipRate) if (now - r.t > 60_000) ipRate.delete(k);
  for (const [p, id] of whereIs) { const pl = places.get(id); const w = pl && pl.who.get(p); if (!w || now - w.at > GO_TTL_MS) whereIs.delete(p); }
}, 20_000).unref();

server.keepAliveTimeout = 65_000;
if (require.main === module) {
  server.listen(PORT, HOST, () => console.log(`relay ouvindo em ${HOST}:${PORT}`));
}
module.exports = { server, stats };
