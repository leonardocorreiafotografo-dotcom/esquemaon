'use strict';
/*
 * Repasse do EsquemaOn: leva pacotes JÁ CIFRADOS de um aparelho a outro. Não lê nada, não guarda nada em disco,
 * não registra conteúdo. Só conhece o apelido interno da noite (8 hex) e a ordem de chegada.
 *   GET  /v1/stream?p=<apelido>&t=<segredo>      fluxo de eventos (SSE): cada "data:" é um pacote em base64
 *   POST /v1/send?to=<apelido>&p=<eu>&t=<segredo> corpo = bytes do pacote (até 24 KB)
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

const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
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
}, 20_000).unref();

server.keepAliveTimeout = 65_000;
if (require.main === module) {
  server.listen(PORT, HOST, () => console.log(`relay ouvindo em ${HOST}:${PORT}`));
}
module.exports = { server, stats };
