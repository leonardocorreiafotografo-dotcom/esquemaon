'use strict';
/*
 * Repasse do EsquemaOn: leva pacotes JÁ CIFRADOS de um aparelho a outro. Não lê nada, não guarda nada em disco,
 * não registra conteúdo. Só conhece o apelido interno da noite (8 hex) e a ordem de chegada.
 *   GET  /v1/stream?p=<apelido>&t=<segredo>      fluxo de eventos (SSE): cada "data:" é um pacote em base64
 *   POST /v1/send?to=<apelido>&p=<eu>&t=<segredo> corpo = bytes do pacote (até 24 KB)
 *   POST /v1/here?p&t&id&s=reg|in|going|out[&lat&lng&n][&x&y][&la&lo][&bt=a,b][&k]
 *        presença anônima: posição (x,y) e quem o Bluetooth viu (bt); reg cria/renova a casa (k = código do gerente)
 *   POST /v1/spot?p&t&lat&lng&n&x&y       ponto avulso criado no mapa (entrada direta, fica fixo com 2 entradas)
 *   POST /v1/claim?p&t&id&who&c       pedido de dono/gerente (credenciamento, aprovado pelo dono do app)
 *   GET  /v1/places?lat&lng&r=<km>     lugares perto: só faixas (lvl 0/1/2) e números a partir de 10 pessoas
 *   GET  /v1/wave?id[&d]               onda de movimento por hora (0 a 1, sem quantidades)
 *   /v1/admin, /v1/gerente             painéis (dono do app e gerente credenciado)
 *   GET  /health
 * Lugares, ondas e pedidos ficam em STATE_DIRECTORY/places.json (nunca pessoas nem mensagens).
 */
const http = require('http');
const crypto = require('crypto');
const { createPlaces } = require('./places.js');
const { panels: makePanels } = require('./panels.js');

const places = createPlaces({ dataDir: process.env.STATE_DIRECTORY || process.env.DATA_DIR || null });
const PLACE_ID = /^[0-9a-f]{12}$/;

const PORT = parseInt(process.env.PORT || '8787', 10);
const HOST = process.env.HOST || '127.0.0.1';
const MAX_BODY = 24 * 1024;
const QUEUE_TTL_MS = 90_000;
const QUEUE_MAX_PER = 40;
const QUEUE_MAX_TOTAL = 5000;
const OWNER_TTL_MS = 24 * 3600_000;
const RATE_WINDOW_MS = 10_000;
const RATE_MAX = 60;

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
function json(res, code, o) { res.writeHead(code, { 'content-type': 'application/json', 'cache-control': 'no-store' }); res.end(JSON.stringify(o)); }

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

function ipLimited(req) {
  const ip = String(req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').split(',')[0].trim();
  const now = Date.now(); const r = ipRate.get(ip);
  if (!r || now - r.t > 60_000) { ipRate.set(ip, { n: 1, t: now }); return false; }
  return ++r.n > 40;
}

let panels = null;

const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');

  if (u.pathname.startsWith('/v1/admin') || u.pathname.startsWith('/v1/gerente')) return panels(req, res, u);

  if (req.method === 'POST' && u.pathname === '/v1/here') {
    const q = Object.fromEntries(u.searchParams);
    const p = q.p; const h = tokenOk(p, q.t);
    if (!h || !PLACE_ID.test(q.id || '') || !['reg', 'in', 'going', 'out'].includes(q.s)) return bad(res, 400, 'parametros');
    if (!bind(p, h)) return bad(res, 403, 'apelido em uso');
    if (limited(p)) return bad(res, 429, 'devagar');
    q.bt = (q.bt || '').split(',').filter(Boolean);
    let code;
    if (q.s === 'reg') {
      const own = q.k && places.managerOk(q.id, q.k);
      if (places.get(q.id)?.owner && !own) code = 204;
      else code = places.reg(p, q.id, parseFloat(q.lat), parseFloat(q.lng), (q.n || '').trim(), own);
    } else code = places.here(p, q.id, q.s, q);
    res.writeHead(code); return res.end();
  }

  if (req.method === 'POST' && u.pathname === '/v1/spot') {
    const q = Object.fromEntries(u.searchParams);
    const h = tokenOk(q.p, q.t);
    if (!h) return bad(res, 400, 'parametros');
    if (!bind(q.p, h)) return bad(res, 403, 'apelido em uso');
    if (limited(q.p)) return bad(res, 429, 'devagar');
    const r = places.spot(q.p, parseFloat(q.lat), parseFloat(q.lng), (q.n || '').trim(), parseFloat(q.x), parseFloat(q.y));
    if (!r.id) return bad(res, r.code);
    return json(res, r.code, { id: r.id });
  }

  if (req.method === 'POST' && u.pathname === '/v1/claim') {
    const q = Object.fromEntries(u.searchParams);
    if (!tokenOk(q.p, q.t)) return bad(res, 400, 'parametros');
    if (ipLimited(req)) return bad(res, 429, 'devagar');
    const code = places.claim(q.p, q.id, q.who, q.c);
    res.writeHead(code); return res.end();
  }

  if (req.method === 'GET' && u.pathname === '/v1/places') {
    if (ipLimited(req)) return bad(res, 429, 'devagar');
    const lat = parseFloat(u.searchParams.get('lat')), lng = parseFloat(u.searchParams.get('lng'));
    const r = Math.min(parseFloat(u.searchParams.get('r') || '30') || 30, 100);
    if (!(lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180)) return bad(res, 400, 'parametros');
    return json(res, 200, places.list(lat, lng, r));
  }

  if (req.method === 'GET' && u.pathname === '/v1/wave') {
    if (ipLimited(req)) return bad(res, 429, 'devagar');
    const id = u.searchParams.get('id') || '';
    if (!PLACE_ID.test(id)) return bad(res, 400, 'parametros');
    const d = u.searchParams.get('d'); const w = places.wave(id, d == null ? undefined : (parseInt(d, 10) % 7 + 7) % 7);
    return json(res, 200, { w: w || [] });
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
  for (const [p, o] of owners) if (now - o.at > OWNER_TTL_MS) owners.delete(p);
  for (const [p, r] of rate) if (now - r.t > RATE_WINDOW_MS) rate.delete(p);
  for (const [k, r] of ipRate) if (now - r.t > 60_000) ipRate.delete(k);
  places.tick();
}, 20_000).unref();

panels = makePanels({ places, json, bad, ipLimited });
server.keepAliveTimeout = 65_000;
if (require.main === module) {
  server.listen(PORT, HOST, () => console.log(`relay ouvindo em ${HOST}:${PORT}`));
}
process.on('SIGTERM', () => { places.save(); process.exit(0); });
module.exports = { server, stats, places };
