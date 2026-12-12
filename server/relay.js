'use strict';
/*
 * Repasse do EsquemaOn: leva pacotes JÁ CIFRADOS de um aparelho a outro. Não lê nada, não guarda nada em disco,
 * não registra conteúdo. Só conhece o apelido interno da noite (8 hex) e a ordem de chegada.
 *   GET  /v1/stream?p=<apelido>&t=<segredo>[&g=<canal>,<canal>]  fluxo de eventos (SSE): cada "data:" é um pacote em base64.
 *        g = canais (16 hex, sempre um resumo de mão única): células da região (radar por GPS, mudam a cada noite),
 *        o lugar (resumo da chave do QR) e as galeras (resumo da chave da galera). O servidor nunca vê as chaves.
 *   POST /v1/topic?g=<canal>&p=<eu>&t=<segredo>   (também /v1/crew) corpo = pacote JÁ cifrado; vai para quem está
 *        ouvindo o mesmo canal agora (sem fila: presença é reenviada a cada 25 s, galera a cada minuto)
 *   POST /v1/send?to=<apelido>&p=<eu>&t=<segredo> corpo = bytes do pacote (até 24 KB)
 *   POST /v1/here?p&t&id&s=reg|in|going|out[&lat&lng&n][&x&y&g&acc][&la&lo][&k]
 *        presença anônima: posição (x,y) com precisão do GPS (g=1, acc); reg cria/renova a casa (k = código do gerente)
 *   POST /v1/spot?p&t&lat&lng&n&x&y       ponto avulso criado no mapa (entrada direta, fica fixo com 2 entradas)
 *   POST /v1/claim?p&t&id&who&c       pedido de dono/gerente (credenciamento, aprovado pelo dono do app)
 *   POST /v1/report?p&t&w=<apelido>&dv&why=assedio|insistente|falso[&id]  denúncia (lista no painel do dono)
 *   GET  /v1/places?lat&lng&r=<km>     lugares perto: só faixas (lvl 0/1/2) e números a partir de 10 pessoas
 *   GET  /v1/wave?id[&d]               onda de movimento por hora (0 a 1, sem quantidades)
 *   /v1/admin, /v1/gerente             painéis (dono do app e gerente credenciado)
 *   POST /v1/radar/on?p&t  corpo JSON {x,y,acc,nick,thumb,adult}: entra no radar local (só memória, 3 min)
 *   POST /v1/radar/off?p&t  sai do radar
 *   GET  /v1/radar/near?p&t&x&y  quem está a até 100 m (ponto borrado; nome e foto só para quem está ON)
 *        versão por link: o corpo do /on leva sg={w,a,tp,sk,rc} (quem sou, idade, o que topo, quem quero, como me
 *        reconhecer). Só aparece quem combina dos dois lados; quem deu esquema se vê no ponto exato (m=1).
 *   POST /v1/radar/like?p&t&to&m  interesse com prazo m (5|10|15|20 min): a pessoa é avisada na hora e vê quem foi;
 *                                 se for dos dois, deu esquema. Sem resposta ou com "agora não", no fim do prazo os dois somem
 *   POST /v1/radar/hide?p&t&to    "agora não" / ocultar: um some para o outro (quem marcou só percebe no fim do prazo)
 *   POST /v1/radar/unlike?p&t&to  desiste do interesse (e desfaz o esquema)
 *   GET  /v1/tile/z/x/y           mapa de fundo (ruas), repassado e guardado aqui: o celular não fala com o serviço de mapas
 *   POST /v1/radar/act?p&t&to&a=ok|going|come|here|bye|met   recado entre quem deu esquema (ok: ela aceita se aproximar,
 *        e só então liga o ponto exato e a linha; going|come|here antes disso respondem 409; met: encontro concluído)
 *   POST /v1/radar/pics?p&t       corpo JSON {b:[jpeg, jpeg]}: até 2 fotos de corpo inteiro da noite (só memória, 12 h)
 *   Grupos de amigas (sem conta, sem foto; só apelidos): GET /v1/grupo/mine · GET /v1/grupo/peek?k · POST /v1/grupo/new
 *        (n, pn, x, y, r, at, w, ap=approve|open, inv=owner|members, nick) · join?k&nick · decide?g&to&ok · kick?g&to · leave?g
 *        · set?g&ap&inv&closed=1|0 · rotate?g · end?g
 *        · POST photo?g (corpo {th}: foto provisória, só antes do dia) · GET pics?g (fotos dos membros, só para membros). Ver grupos.js.
 *   Apresentar um amigo(a) (Esquematizar ou qualquer pessoa): GET /v1/apres/mates · POST /v1/apres/new?for&to&x=frase · GET /v1/apres/mine
 *        · POST /v1/apres/decide?r&ok=1|0 · POST /v1/apres/swap?from=<amigo> (quem recebeu recusa o amigo e quer quem o apontou) (só o amigo decide; nada chega a quem foi apontado antes). near?for=<amigo> serve ao
 *        Esquematizar (fotos pequenas, sem nome nem dados). Ver apresenta.js.
 *   GET  /v1/radar/pics?p&t&to    as fotos de corpo inteiro de quem eu posso ver no radar (ou com quem deu esquema)
 *   POST /v1/radar/say?p&t&to&x   chat do encontro: 5 mensagens de cada lado, até 140 caracteres
 *        Um interesse por vez: like responde 423 {busy:'int'|'esq', id} se já há um esperando ou um encontro em andamento
 *   POST /v1/radar/block?p&t&to   bloqueia: um some para o outro
 *   GET  /v1/radar/mine?p&t       meus interesses, os do meu par (casal), meus esquemas e cp (0 sozinho, 1 casal
 *                                 esperando o par, 2 casal completo)
 *        Casal: cada um entra pelo próprio celular com sg.w='c', g, rl e a mesma ck; vira um perfil só (duas fotos)
 *        quando os dois estão ON, e o interesse do casal só vale com o sim dos dois.
 *   GET  /app/             o PWA (instalável): index.html, manifest, sw.js
 *   GET  /health
 * Lugares, ondas e pedidos ficam em STATE_DIRECTORY/places.json (nunca pessoas nem mensagens).
 */
const http = require('http');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { createPlaces } = require('./places.js');
const { createRadar } = require('./radar.js');
const { createEsquema } = require('./esquema.js');
const { createGrupos } = require('./grupos.js');
const { createSaidas } = require('./saidas.js');
const { createApresenta } = require('./apresenta.js');
const { createContatos } = require('./contatos.js');
const { createWebPush } = require('./webpush.js');
const { rude } = require('./words.js');
const { panels: makePanels } = require('./panels.js');
const { createAccounts } = require('./accounts.js');
const { dono: makeDono } = require('./dono.js');
const { cleanName, WHY } = require('./words.js');

const places = createPlaces({ dataDir: process.env.STATE_DIRECTORY || process.env.DATA_DIR || null, adminKey: process.env.ADMIN_KEY || null });
const acct = createAccounts({ dataDir: process.env.STATE_DIRECTORY || process.env.DATA_DIR || null, places });
places.setRadius((pl) => acct.radiusOf(pl));                 // tamanho do lugar conforme o plano
// Esquema (versão por link): o aviso vai pelo mesmo fluxo de eventos, como JSON em base64 (o app Android ignora).
// Casal: cada um no próprio celular; o radar sabe quem forma cada casal (groups).
// Avisos com a tela apagada (Web Push): só o TIPO do aviso viaja (cifrado); o texto é montado no aparelho.
const wpush = createWebPush({ dataDir: process.env.STATE_DIRECTORY || process.env.DATA_DIR || null });
const PUSH_KINDS = new Set(['int', 'esq', 'msg', 'apr', 'gpend', 'ap', 'amigo', 'sai', 'saia', 'gconv']);
/** Avisa um apelido: pelo fluxo aberto (se estiver) e, para o que importa, também por Web Push. */
function tellTo(to, o) {
  push(to, Buffer.from(JSON.stringify(o)).toString('base64'));
  if (o && PUSH_KINDS.has(o.k) && !o.me) { const ow = owners.get(to); if (ow) wpush.send(ow.th, o.k).catch(() => {}); }
}
// Contatos que duram mais que a noite: amigos(as) e bloqueados, ligados ao aparelho (hash do token), não ao apelido do dia.
const contatos = createContatos({
  dataDir: process.env.STATE_DIRECTORY || process.env.DATA_DIR || null,
  dkOf: (p) => { const o = owners.get(p); return o ? o.th : null; },
  pOf: (d) => { let best = null, at = 0; for (const [p, o] of owners) if (o.th === d && Date.now() - o.at < OWNER_TTL_MS && o.at >= at) { best = p; at = o.at; } return best; },
});
const pOfDk = (d) => { let best = null, at = 0; for (const [p, o] of owners) if (o.th === d && Date.now() - o.at < OWNER_TTL_MS && o.at >= at) { best = p; at = o.at; } return best; };
const keyOf = (p) => { const o = owners.get(p); return o ? o.th : p; };
/** Avisa um aparelho pela chave estável: no app, se estiver aberto, e por Web Push, mesmo com o app fechado. */
function tellKey(key, o) {
  const p = pOfDk(key); if (p) push(p, Buffer.from(JSON.stringify(o)).toString('base64'));
  if (o && PUSH_KINDS.has(o.k) && !o.me) wpush.send(key, o.k).catch(() => {});
}
// Quem posso chamar: amigos(as) (mesmo fora do app agora) e gente dos meus grupos.
const targetsOf = (p) => {
  const m = new Map();
  for (const f of contatos.friends(p)) { const k = contatos.friendDk(p, f.f); if (k) m.set(f.f, { key: k, nick: f.nick }); }
  for (const x of grupos.matesOf(p)) { const k = owners.get(x.id) ? owners.get(x.id).th : null; if (k && !m.has(x.id)) m.set(x.id, { key: k, nick: x.nick }); }
  return m;
};
const esquema = createEsquema({
  stable: (a, b) => contatos.blocked(a, b),
  notify: tellTo,
  groups: { entityId: (p) => radar.entityId(p), members: (e) => radar.members(e) },
  needs: (e) => radar.hasWoman(e),                             // a aproximação só liga depois do sim dela
});
const grupos = createGrupos({ friends: contatos, blocked: (a, b) => contatos.blocked(a, b), notify: tellTo, dayThumb: (p) => radar.dayThumb(p), keyOf, notifyKey: tellKey, resolve: (p, id) => targetsOf(p).get(id) || null });
const saidas = createSaidas({ notify: tellTo, keyOf, notifyKey: tellKey, targets: targetsOf, groupMembers: (p, g) => grupos.membersOf(p, g).map((m) => ({ key: keyOf(m.id), nick: m.nick })), blockedKey: (a, b) => contatos.blockedDk(a, b) });
const radar = createRadar({ rel: esquema, grupos, bloq: contatos, goingOf: (p) => places.going(p) });
const apres = createApresenta({ esquema, radar, grupos, rude, notify: tellTo });
const PWA_DIR = process.env.PWA_DIR || path.join(__dirname, 'pwa');
const STATIC = { 'index.html': 'text/html; charset=utf-8', 'convite.html': 'text/html; charset=utf-8', 'demo.html': 'text/html; charset=utf-8', 'sim.json': 'application/json', 'face.js': 'text/javascript; charset=utf-8', 'facefinder.bin': 'application/octet-stream', 'manifest.webmanifest': 'application/manifest+json', 'sw.js': 'text/javascript; charset=utf-8', 'icon-192.png': 'image/png', 'icon-512.png': 'image/png', 'logo.png': 'image/png' };
const PLACE_ID = /^[0-9a-f]{12}$/;

// ------------------------------------------------------------------ mapa de fundo (marca d'água): ruas do OpenStreetMap (TILE_URL troca a fonte)
// O servidor busca e guarda as imagens; o celular só fala com este servidor (o serviço de mapas não vê quem está onde).
const TILE_URL = process.env.TILE_URL || 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';
const tileCache = new Map();          // "z/x/y" -> Buffer (mais recentes no fim)
const TILE_MAX = 3000;
const tileWait = new Map();           // "z/x/y" -> [callbacks] (pedidos iguais ao mesmo tempo viram um só)
const tileHits = new Map();           // ip -> { n, at }
function tile(req, res, u) {
  const m = u.pathname.match(/^\/v1\/tile\/(\d{1,2})\/(\d{1,7})\/(\d{1,7})(?:\.png)?$/);
  if (!m) return bad(res, 400, 'parametros');
  const [z, x, y] = m.slice(1).map(Number); const n = 2 ** z;
  if (z > 19 || x >= n || y >= n) return bad(res, 400, 'parametros');
  const ip = clientIp(req); const t = Date.now();
  let h = tileHits.get(ip); if (!h || t - h.at > 60_000) { h = { n: 0, at: t }; tileHits.set(ip, h); }
  if (++h.n > 600) return bad(res, 429, 'devagar');
  const k = z + '/' + x + '/' + y;
  const send = (buf) => {
    if (!buf) return bad(res, 502, 'mapa');
    res.writeHead(200, { 'content-type': 'image/png', 'cache-control': 'public, max-age=604800', 'x-content-type-options': 'nosniff' }); res.end(buf);
  };
  const c = tileCache.get(k); if (c) { tileCache.delete(k); tileCache.set(k, c); return send(c); }
  if (tileWait.has(k)) { tileWait.get(k).push(send); return; }
  tileWait.set(k, [send]);
  const done = (buf) => { const l = tileWait.get(k) || []; tileWait.delete(k); if (buf) { tileCache.set(k, buf); if (tileCache.size > TILE_MAX) tileCache.delete(tileCache.keys().next().value); } l.forEach((f) => f(buf)); };
  const url = TILE_URL.replace('{z}', z).replace('{x}', x).replace('{y}', y);
  const lib = url.startsWith('https:') ? require('https') : http;
  const rq = lib.get(url, { headers: { 'user-agent': 'EsquemaOn/1 (+https://srv2189090.hstgr.cloud/app/)' }, timeout: 8000 }, (r) => {
    if (r.statusCode !== 200) { r.resume(); return done(null); }
    const parts = []; let len = 0;
    r.on('data', (d) => { len += d.length; if (len > 400_000) { r.destroy(); return; } parts.push(d); });
    r.on('end', () => done(len <= 400_000 ? Buffer.concat(parts) : null));
    r.on('error', () => done(null));
  });
  rq.on('timeout', () => rq.destroy()); rq.on('error', () => done(null));
}

const PORT = parseInt(process.env.PORT || '8787', 10);
const HOST = process.env.HOST || '127.0.0.1';
const MAX_BODY = 24 * 1024;
const PICS_BODY = 72 * 1024;       // fotos de corpo inteiro: até 2, de até 30 mil caracteres cada
const PIC_MAX = 30_000;
const pics = new Map();            // apelido -> { b: [jpeg], at }  (só memória, some em 12 h)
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
const topics = new Map();    // canal (célula, lugar ou galera) -> Set(apelido)   (só na memória)
const TOPIC = /^[0-9a-f]{16}$/;
const MAX_TOPICS = 16;   // 9 células da região + 1 lugar + até 4 galeras (+ folga)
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

/** IP de quem chamou. O cabeçalho x-forwarded-for só vale quando a conexão vem do proxy local (Caddy/nginx na mesma
 *  máquina); de fora, qualquer um poderia inventar o cabeçalho para fugir do limite. */
function clientIp(req) {
  const peer = String(req.socket.remoteAddress || '');
  const local = peer === '127.0.0.1' || peer === '::1' || peer === '::ffff:127.0.0.1';
  const fwd = local ? String(req.headers['x-forwarded-for'] || '').split(',')[0].trim() : '';
  return fwd || peer;
}

function ipLimited(req) {
  const ip = clientIp(req);
  const now = Date.now(); const r = ipRate.get(ip);
  if (!r || now - r.t > 60_000) { ipRate.set(ip, { n: 1, t: now }); return false; }
  return ++r.n > 40;
}

function unsubscribe(p, list) {
  for (const x of list || []) { const set = topics.get(x); if (set) { set.delete(p); if (!set.size) topics.delete(x); } }
}

let panels = null, donoApi = null;

const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');

  if (u.pathname.startsWith('/v1/admin') || u.pathname.startsWith('/v1/gerente')) return panels(req, res, u);
  if (u.pathname === '/v1/dono' || u.pathname.startsWith('/v1/dono/')) return donoApi(req, res, u);
  if (req.method === 'GET' && u.pathname === '/v1/logo') {                 // logo aprovada de um lugar com plano de marca ativo
    const id = u.searchParams.get('id') || ''; const l = PLACE_ID.test(id) ? acct.logo(id) : null; if (!l) return bad(res, 404, 'nao');
    res.writeHead(200, { 'content-type': l.mime, 'cache-control': 'public, max-age=300', 'x-content-type-options': 'nosniff', 'content-security-policy': "default-src 'none'" }); return res.end(l.buf);
  }

  if (req.method === 'POST' && u.pathname === '/v1/here') {
    const q = Object.fromEntries(u.searchParams);
    const p = q.p; const h = tokenOk(p, q.t);
    if (!h || !PLACE_ID.test(q.id || '') || !['reg', 'in', 'going', 'out', 'vou', 'naovou'].includes(q.s)) return bad(res, 400, 'parametros');
    if (!bind(p, h)) return bad(res, 403, 'apelido em uso');
    if (limited(p)) return bad(res, 429, 'devagar');
    let code;
    if (q.s === 'reg') {
      const own = q.k && places.managerOk(q.id, q.k);
      if (places.get(q.id)?.owner && !own) code = 204;
      else {
        const nm = places.get(q.id) && !own ? { ok: true, name: (q.n || '').trim() } : cleanName(q.n, own ? 5 : 3);          // só nome novo é conferido; ninguém renomeia lugar que existe
        if (!nm.ok) return bad(res, 400, 'nome:' + nm.why);
        code = places.reg(p, q.id, parseFloat(q.lat), parseFloat(q.lng), nm.name, own);
      }
    } else if (q.s === 'vou' || q.s === 'naovou') code = places.rsvp(p, q.id, q.s === 'vou');   // festa com data: programar a ida
    else code = places.here(p, q.id, q.s, q);
    res.writeHead(code); return res.end();
  }

  if (req.method === 'POST' && u.pathname === '/v1/spot') {
    const q = Object.fromEntries(u.searchParams);
    const h = tokenOk(q.p, q.t);
    if (!h) return bad(res, 400, 'parametros');
    if (!bind(q.p, h)) return bad(res, 403, 'apelido em uso');
    if (limited(q.p)) return bad(res, 429, 'devagar');
    const nm = cleanName(q.n, 3); if (!nm.ok) return bad(res, 400, 'nome:' + nm.why);     // até 3 palavras, sem palavrão nem contato
    const r = places.spot(q.p, parseFloat(q.lat), parseFloat(q.lng), nm.name, parseFloat(q.x), parseFloat(q.y));
    if (!r.id) return bad(res, r.code);
    return json(res, r.code, { id: r.id });
  }

  if (req.method === 'POST' && u.pathname === '/v1/report') {
    const q = Object.fromEntries(u.searchParams);
    if (!tokenOk(q.p, q.t)) return bad(res, 400, 'parametros');
    if (ipLimited(req)) return bad(res, 429, 'devagar');
    res.writeHead(places.report(q.p, q.w, q.dv, q.why, q.id)); return res.end();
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
    const festas = u.searchParams.get('f') === '1';                        // só festas, no Brasil todo (sem limite de distância)
    const r = festas ? 20000 : Math.min(parseFloat(u.searchParams.get('r') || '30') || 30, 100);
    if (!(lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180)) return bad(res, 400, 'parametros');
    const out = [];
    for (const o of places.list(lat, lng, r)) {
      const pl = o.k === 'a' ? null : places.get(o.id);
      if (pl && !acct.visible(pl)) continue;                                // festa ainda não paga: não aparece
      if (festas && (!pl || !pl.ev)) continue;
      if (pl) { o.t = acct.tierOf(pl); Object.assign(o, acct.looks(pl)); if (o.ev && !acct.evOpen(pl)) { delete o.ev; delete o.vao; } if (festas && !o.ev) continue; }   // faixa, destaque; a data só aparece na janela do plano
      const b = o.cred ? acct.brandOf(o.id) : null; out.push(b ? { ...o, ...b } : o);
    }
    return json(res, 200, out);
  }

  if (req.method === 'GET' && u.pathname === '/v1/wave') {
    if (ipLimited(req)) return bad(res, 429, 'devagar');
    const id = u.searchParams.get('id') || '';
    if (!PLACE_ID.test(id)) return bad(res, 400, 'parametros');
    const d = u.searchParams.get('d'); const w = places.wave(id, d == null ? undefined : (parseInt(d, 10) % 7 + 7) % 7);
    return json(res, 200, { w: w || [] });
  }

  if (req.method === 'GET' && u.pathname === '/health') return bad(res, 200, 'ok');
  if (req.method === 'GET' && u.pathname === '/v1/push/key') return json(res, 200, { k: wpush.publicKey });

  if (req.method === 'GET' && (u.pathname === '/app' || u.pathname.startsWith('/app/'))) {
    if (u.pathname === '/app') { res.writeHead(301, { location: '/app/' }); return res.end(); }
    const name = u.pathname === '/app/convite' ? 'convite.html' : (u.pathname.slice(5) || 'index.html');   // /app/convite: página para divulgar
    if (!Object.prototype.hasOwnProperty.call(STATIC, name)) return bad(res, 404, 'nao');
    fs.readFile(path.join(PWA_DIR, name), (err, buf) => {
      if (err) return bad(res, 404, 'nao');
      res.writeHead(200, { 'content-type': STATIC[name], 'cache-control': name === 'sw.js' || name.endsWith('.html') ? 'no-cache' : 'public, max-age=86400', 'x-content-type-options': 'nosniff' });
      res.end(buf);
    });
    return;
  }

  if (req.method === 'GET' && u.pathname.startsWith('/v1/tile/')) return tile(req, res, u);

  if (u.pathname.startsWith('/v1/radar/') || u.pathname.startsWith('/v1/grupo/') || u.pathname.startsWith('/v1/saida/') || u.pathname.startsWith('/v1/apres/') || u.pathname.startsWith('/v1/amigo/') || u.pathname.startsWith('/v1/bloq/') || u.pathname.startsWith('/v1/push/')) {
    const p = u.searchParams.get('p'); const h = tokenOk(p, u.searchParams.get('t'));
    if (!h) return bad(res, 400, 'parametros');
    if (!bind(p, h)) return bad(res, 403, 'apelido em uso');
    if (limited(p)) return bad(res, 429, 'devagar');
    if (u.pathname.startsWith('/v1/push/')) {                                   // inscrição para receber avisos com a tela apagada
      const a = u.pathname.slice('/v1/push/'.length); if (req.method !== 'POST') return bad(res, 404, 'nao');
      if (a === 'off') { wpush.remove(h); res.writeHead(204); return res.end(); }
      if (a === 'sub') {
        const chunks = []; let n = 0; let dead = false;
        req.on('data', (c) => { n += c.length; if (n > 4096) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
        req.on('end', () => {
          if (dead) return;
          let o; try { o = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch (_) { return bad(res, 400, 'json'); }
          res.writeHead(wpush.add(h, o)); res.end();
        });
        return;
      }
      return bad(res, 404, 'nao');
    }
    if (u.pathname.startsWith('/v1/amigo/')) {                                // amigos(as) fora de grupo, por link
      const sp = u.searchParams; const a = u.pathname.slice('/v1/amigo/'.length);
      if (req.method === 'GET' && a === 'mine') return json(res, 200, contatos.friends(p).map((f) => { const on = f.known && radar.introOk(f.id) ? 1 : 0; const o = { f: f.f, nick: f.nick, on, par: f.par, parOk: f.parOk }; if (on) o.id = f.id; return o; }));
      if (req.method === 'GET' && a === 'peek') { const k = sp.get('k') || ''; const v = /^[0-9a-f]{24}$/.test(k) ? contatos.peek(k) : null; return v ? json(res, 200, v) : bad(res, 404, 'nao'); }
      if (req.method === 'GET' && a === 'pics') return json(res, 200, contatos.friendPhotos(p));         // fotos padrão dos meus amigos(as)
      if (req.method !== 'POST') return bad(res, 404, 'nao');
      if (a === 'photo') {                                                    // minha foto padrão: só amigos(as), grupos e convites; vale até a próxima
        const chunks = []; let n = 0; let dead = false;
        req.on('data', (c) => { n += c.length; if (n > 24 * 1024) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
        req.on('end', () => {
          if (dead) return;
          let o; try { o = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch (_) { return bad(res, 400, 'json'); }
          const code = contatos.setPhoto(p, o && o.th); res.writeHead(code); res.end();
        });
        return;
      }
      if (a === 'par') { const f = sp.get('f') || ''; if (f && !/^[0-9a-f]{12}$/.test(f)) return bad(res, 400, 'parametros'); res.writeHead(contatos.setPartner(p, f)); return res.end(); }
      if (a === 'new') { const r = contatos.invite(p, sp.get('nick')); return r.code === 200 ? json(res, 200, { k: r.k }) : bad(res, r.code, 'nao'); }
      if (a === 'join') {
        const k = sp.get('k') || ''; if (!/^[0-9a-f]{24}$/.test(k)) return bad(res, 400, 'parametros');
        const r = contatos.join(p, k, sp.get('nick')); if (r.code !== 200) return bad(res, r.code, 'nao');
        if (r.other) tellTo(r.other, { k: 'amigo', id: p });
        return json(res, 200, { nick: r.nick });
      }
      if (a === 'del') { const f = sp.get('f') || ''; if (!/^[0-9a-f]{12}$/.test(f)) return bad(res, 400, 'parametros'); res.writeHead(contatos.remove(p, f)); return res.end(); }
      return bad(res, 404, 'nao');
    }
    if (u.pathname.startsWith('/v1/bloq/')) {                                  // bloqueados (valem além da noite, para os dois lados)
      const sp = u.searchParams; const a = u.pathname.slice('/v1/bloq/'.length);
      if (req.method === 'GET' && a === 'mine') return json(res, 200, contatos.blockList(p));
      if (req.method === 'POST' && a === 'off') {
        const b = sp.get('b') || '', to = sp.get('to') || '';
        if (!/^[0-9a-f]{12}$/.test(b) && !PSEUDO.test(to)) return bad(res, 400, 'parametros');
        const nicks = contatos.unblock(p, /^[0-9a-f]{12}$/.test(b) ? { b } : { to });
        if (!nicks) return bad(res, 404, 'nao');
        for (const q of nicks) esquema.unblock(p, q); if (PSEUDO.test(to)) esquema.unblock(p, to);
        res.writeHead(204); return res.end();
      }
      return bad(res, 404, 'nao');
    }
    if (u.pathname.startsWith('/v1/apres/')) {                                // apresentar um amigo(a): só segue se o amigo autorizar
      const sp = u.searchParams; const a = u.pathname.slice('/v1/apres/'.length);
      if (req.method === 'GET' && a === 'mine') return json(res, 200, apres.mine(p));
      if (req.method === 'GET' && a === 'mates') return json(res, 200, grupos.matesOf(p).map((m) => ({ ...m, on: radar.introOk(m.id) ? 1 : 0 })));
      if (req.method !== 'POST') return bad(res, 404, 'nao');
      if (a === 'new') {
        const r = apres.create(p, { for: sp.get('for'), to: sp.get('to'), t: sp.get('x') });
        return r.code === 200 ? json(res, 200, { id: r.id, s: r.s }) : bad(res, r.code, r.why || 'nao');
      }
      if (a === 'swap') {                                                    // recusa o amigo e quer quem o apontou
        const fr = sp.get('from') || ''; if (!PSEUDO.test(fr)) return bad(res, 400, 'parametros');
        const r = apres.swap(p, fr);
        if (r.code === 423) return json(res, 423, { busy: r.busy, id: r.id });
        return r.code === 200 ? json(res, 200, { match: r.match, par: r.par, s: r.s, a: r.a }) : bad(res, r.code, 'nao');
      }
      if (a === 'decide') {
        const r = apres.decide(p, sp.get('r') || '', sp.get('ok') === '1');
        if (r.code === 204) { res.writeHead(204); return res.end(); }
        if (r.code === 423) return json(res, 423, { busy: r.busy, id: r.id });
        return r.code === 200 ? json(res, 200, { match: r.match, par: r.par, s: r.s }) : bad(res, r.code, 'nao');
      }
      return bad(res, 404, 'nao');
    }
    if (u.pathname.startsWith('/v1/saida/')) {                                // convite para sair: amigos(as) e grupo fixo, com link para o WhatsApp
      const sp = u.searchParams; const a = u.pathname.slice('/v1/saida/'.length);
      const s = sp.get('s') || '', k = sp.get('k') || '';
      const sOk = /^[0-9a-f]{12}$/.test(s), kOk = /^[0-9a-f]{24}$/.test(k);
      const R = (code) => (code === 204 ? (res.writeHead(204), res.end()) : bad(res, code, 'nao'));
      if (req.method === 'GET' && a === 'mine') { const l = saidas.mine(p); l.inc = l.inc.map(({ ow, ...x }) => { const t = ow && contatos.areFriendKey(p, ow) ? contatos.photoOfDk(ow) : ''; return t ? { ...x, th: t } : x; }); return json(res, 200, l); }
      if (req.method === 'GET' && a === 'peek') { const o = kOk && saidas.peek(k); return o ? json(res, 200, o) : bad(res, 404, 'nao'); }
      if (req.method !== 'POST') return bad(res, 404, 'nao');
      if (a === 'new') {
        const ids = (sp.get('to') || '').split(',').filter((x) => PSEUDO.test(x) || /^[0-9a-f]{12}$/.test(x)), gs = (sp.get('g') || '').split(',').filter((x) => /^[0-9a-f]{12}$/.test(x));
        const o = { pn: sp.get('pn'), lat: parseFloat(sp.get('x')), lng: parseFloat(sp.get('y')), at: sp.get('at'), nick: sp.get('nick'), to: ids, g: gs };
        const pid = sp.get('pid') || '', fp = /^[0-9a-f]{12}$/.test(pid) ? places.get(pid) : null;
        if (fp && fp.ev && acct.planOf(fp.id)) {                           // festa paga com data: nome, lugar, data e marca vêm do servidor
          const br = acct.brandOf(fp.id) || {}; o.pn = fp.n; o.lat = fp.lat; o.lng = fp.lng; o.at = fp.ev.from; o.fe = { pid: fp.id, from: fp.ev.from, until: fp.ev.until, col: br.col, lg: br.lg };
        }
        const r = saidas.create(p, o);
        return r.code === 200 ? json(res, 200, { id: r.id, k: r.k, n: r.n }) : bad(res, r.code, 'nao');
      }
      if (a === 'resp') { if (!sOk && !kOk) return bad(res, 400, 'parametros'); return R(saidas.answer(p, sOk ? { id: s } : { k, nick: sp.get('nick') }, sp.get('ok') === '1')); }
      if (a === 'cancel') return sOk ? R(saidas.cancel(p, s)) : bad(res, 400, 'parametros');
      return bad(res, 404, 'nao');
    }
    if (u.pathname.startsWith('/v1/grupo/')) {                                // grupos de amigas (sem conta, sem foto)
      const sp = u.searchParams; const g = sp.get('g') || ''; const to = sp.get('to') || ''; const k = sp.get('k') || '';
      const gOk = /^[0-9a-f]{12}$/.test(g), kOk = /^[0-9a-f]{24}$/.test(k), toOk = PSEUDO.test(to);
      const R = (code) => (code === 204 ? (res.writeHead(204), res.end()) : bad(res, code, 'nao'));
      const a = u.pathname.slice('/v1/grupo/'.length);
      if (req.method === 'GET' && a === 'mine') return json(res, 200, grupos.mine(p).map((x) => (x.mem ? { ...x, mem: x.mem.map((m) => (m.ph || !contatos.photoOfDk(keyOf(m.id)) ? m : { ...m, ph: 3 })) } : x)));   // ph 3: foto padrão
      if (req.method === 'GET' && a === 'peek') { const o = kOk && grupos.peek(k); return o ? json(res, 200, o) : bad(res, 404, 'nao'); }
      if (req.method === 'GET' && a === 'pics') { const o = gOk ? grupos.pics(p, g) : null; if (o) for (const m of grupos.membersOf(p, g)) if (!o[m.id]) { const t = contatos.photoOfDk(keyOf(m.id)); if (t) o[m.id] = t; } return o ? json(res, 200, o) : bad(res, 403, 'nao'); }
      if (req.method !== 'POST') return bad(res, 404, 'nao');
      if (a === 'photo') {                                                  // foto provisória (antes do dia); no dia vale a foto do dia
        if (!gOk) return bad(res, 400, 'parametros');
        const chunks = []; let n = 0; let dead = false;
        req.on('data', (c) => { n += c.length; if (n > 24 * 1024) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
        req.on('end', () => {
          if (dead) return;
          let o; try { o = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch (_) { return bad(res, 400, 'json'); }
          return R(grupos.photo(p, g, o && o.th));
        });
        return;
      }
      if (a === 'new') {
        const r = grupos.create(p, { n: sp.get('n'), pn: sp.get('pn'), lat: parseFloat(sp.get('x')), lng: parseFloat(sp.get('y')), r: sp.get('r'), at: sp.get('at'), w: sp.get('w'), ap: sp.get('ap'), inv: sp.get('inv'), nick: sp.get('nick'), add: (sp.get('add') || '').split(',').filter((x) => PSEUDO.test(x) || /^[0-9a-f]{12}$/.test(x)) });
        return r.code === 200 ? json(res, 200, { id: r.id, k: r.k }) : bad(res, r.code, r.why || 'nao');
      }
      if (a === 'join') { if (!kOk) return bad(res, 404, 'nao'); const r = grupos.join(p, sp.get('nick'), k); return r.code === 200 ? json(res, 200, { st: r.st, id: r.id }) : bad(res, r.code, 'nao'); }
      if (!gOk) return bad(res, 400, 'parametros');
      if (a === 'decide') return toOk ? R(grupos.decide(p, g, to, sp.get('ok') === '1')) : bad(res, 400, 'parametros');
      if (a === 'kick') return toOk ? R(grupos.kick(p, g, to)) : bad(res, 400, 'parametros');
      if (a === 'invite') return toOk || /^[0-9a-f]{12}$/.test(to) ? R(grupos.invite(p, g, to)) : bad(res, 400, 'parametros');
      if (a === 'answer') return R(grupos.answer(p, g, sp.get('ok') === '1'));
      if (a === 'leave') return R(grupos.leave(p, g));
      if (a === 'end') return R(grupos.end(p, g));
      if (a === 'set') { const c = sp.get('closed'); return R(grupos.set(p, g, { ap: sp.get('ap'), inv: sp.get('inv'), closed: c === '1' ? true : c === '0' ? false : undefined })); }
      if (a === 'rotate') { const r = grupos.rotate(p, g); return r.code === 200 ? json(res, 200, { k: r.k }) : bad(res, r.code, 'nao'); }
      return bad(res, 404, 'nao');
    }
    if (req.method === 'GET' && u.pathname === '/v1/radar/near') {
      const fo = u.searchParams.get('for');
      const l = radar.near(p, parseFloat(u.searchParams.get('x')), parseFloat(u.searchParams.get('y')), PSEUDO.test(fo || '') ? fo : null);
      return l ? json(res, 200, l) : bad(res, 400, 'parametros');
    }
    if (req.method === 'POST' && u.pathname === '/v1/radar/off') { res.writeHead(radar.off(p)); return res.end(); }
    if (req.method === 'GET' && u.pathname === '/v1/radar/mine') return json(res, 200, { ...esquema.mine(p), cp: radar.coupleState(p), me: radar.entityId(p) });
    if (req.method === 'POST' && ['/v1/radar/like', '/v1/radar/unlike', '/v1/radar/act', '/v1/radar/say', '/v1/radar/block', '/v1/radar/hide'].includes(u.pathname)) {
      const to = u.searchParams.get('to') || '';
      if (!PSEUDO.test(to)) return bad(res, 400, 'parametros');
      if (u.pathname === '/v1/radar/like') {
        const e = radar.entityId(p);
        const r = esquema.like(p, to, !!e && radar.sees(p, to), u.searchParams.get('m'));
        if (r.code === 423) return json(res, 423, { busy: r.busy, id: r.id });
        return r.code === 200 ? json(res, 200, { match: r.match, par: r.par, s: r.s }) : bad(res, r.code, 'nao');
      }
      if (u.pathname === '/v1/radar/say') {
        const r = esquema.say(p, to, (u.searchParams.get('x') || '').slice(0, 2000));
        return r.code === 200 ? json(res, 200, { left: r.left }) : bad(res, r.code, 'nao');
      }
      if (u.pathname === '/v1/radar/hide') { res.writeHead(esquema.hide(p, to)); return res.end(); }
      if (u.pathname === '/v1/radar/unlike') { esquema.unlike(p, to); res.writeHead(204); return res.end(); }
      if (u.pathname === '/v1/radar/act') { res.writeHead(esquema.act(p, to, u.searchParams.get('a'))); return res.end(); }
      const code = esquema.block(p, to);
      if (code === 204) for (const m of radar.members(to)) { const e = radar._ppl.get(m); contatos.block(p, m, e && e.thumb); }   // o bloqueio dura além da noite
      res.writeHead(code); return res.end();
    }
    if (req.method === 'GET' && u.pathname === '/v1/radar/pics') {
      const to = u.searchParams.get('to') || ''; if (!PSEUDO.test(to)) return bad(res, 400, 'parametros');
      const e = radar.entityId(p); if (!e || !(radar.sees(p, to) || esquema.matched(e, to))) return bad(res, 403, 'nao');
      const b = []; for (const m of radar.members(to)) for (const x of (pics.get(m) || { b: [] }).b) if (b.length < 4) b.push(x);
      return json(res, 200, { b });
    }
    if (req.method === 'POST' && u.pathname === '/v1/radar/pics') {
      const chunks = []; let n = 0; let dead = false;
      req.on('data', (c) => { n += c.length; if (n > PICS_BODY) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
      req.on('end', () => {
        if (dead) return;
        let o; try { o = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch (_) { return bad(res, 400, 'json'); }
        const b = Array.isArray(o && o.b) ? o.b : null;
        if (!b || b.length > 2 || !b.every((x) => typeof x === 'string' && x.length <= PIC_MAX && /^data:image\/jpeg;base64,[A-Za-z0-9+/=]+$/.test(x))) return bad(res, 400, 'fotos');
        if (b.length) pics.set(p, { b, at: Date.now() }); else pics.delete(p);
        res.writeHead(204); res.end();
      });
      return;
    }
    if (req.method === 'POST' && u.pathname === '/v1/radar/bg') { res.writeHead(radar.background(p)); return res.end(); }
    if (req.method === 'POST' && u.pathname === '/v1/radar/on') {
      const chunks = []; let n = 0; let dead = false;
      req.on('data', (c) => { n += c.length; if (n > MAX_BODY) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
      req.on('end', () => {
        if (dead) return;
        let o; try { o = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch (_) { return bad(res, 400, 'json'); }
        res.writeHead(radar.on(p, o || {})); res.end();
      });
      return;
    }
    return bad(res, 404, 'nao');
  }

  if (req.method === 'GET' && u.pathname === '/v1/stream') {
    const p = u.searchParams.get('p'); const h = tokenOk(p, u.searchParams.get('t'));
    if (!h) return bad(res, 400, 'parametros');
    if (!bind(p, h)) return bad(res, 403, 'apelido em uso');
    const old = clients.get(p);
    if (old) { try { old.res.end(); } catch (_) { } }
    res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache, no-transform', connection: 'keep-alive', 'x-accel-buffering': 'no' });
    res.write(':ok\n\n');
    const g = [...new Set(String(u.searchParams.get('g') || '').split(',').filter((x) => TOPIC.test(x)))].slice(0, MAX_TOPICS);
    const me = { res, th: h, g };
    clients.set(p, me); stats.streams++;
    if (old) unsubscribe(p, old.g);
    for (const x of g) { let set = topics.get(x); if (!set) { set = new Set(); topics.set(x, set); } set.add(p); }
    const q = queues.get(p);
    if (q) { const now = Date.now(); for (const m of q) if (now - m.at < QUEUE_TTL_MS) res.write('data: ' + m.d + '\n\n'); queued -= q.length; queues.delete(p); }
    req.on('close', () => { if (clients.get(p) === me) { clients.delete(p); unsubscribe(p, me.g); } });
    return;
  }

  if (req.method === 'POST' && (u.pathname === '/v1/topic' || u.pathname === '/v1/crew')) {
    const g = u.searchParams.get('g'); const p = u.searchParams.get('p'); const h = tokenOk(p, u.searchParams.get('t'));
    if (!h || !TOPIC.test(g || '')) return bad(res, 400, 'parametros');
    const o = owners.get(p);
    if (!o || o.th !== h) return bad(res, 403, 'sem registro');
    const set = topics.get(g);
    if (!set || !set.has(p)) return bad(res, 403, 'fora do canal');     // só quem já ouve o canal (sabe a chave) fala nele
    if (limited(p)) return bad(res, 429, 'devagar');
    const chunks = []; let n = 0; let dead = false;
    req.on('data', (c) => { n += c.length; if (n > MAX_BODY) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
    req.on('end', () => {
      if (dead) return;
      if (n < 8) return bad(res, 400, 'vazio');
      const d = Buffer.concat(chunks).toString('base64');
      let sent = 0;
      for (const to of set) if (to !== p) { const c = clients.get(to); if (c) { try { c.res.write('data: ' + d + '\n\n'); sent++; stats.sent++; } catch (_) { } } }
      res.writeHead(204, { 'x-delivered': String(sent) }); res.end();
    });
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
  for (const [k, v] of pics) if (Date.now() - v.at > 12 * 3600_000) pics.delete(k);
  for (const [p, c] of clients) { try { c.res.write(':hb\n\n'); } catch (_) { clients.delete(p); } }
  for (const [ip, h] of tileHits) if (Date.now() - h.at > 60_000) tileHits.delete(ip);
  const now = Date.now();
  for (const [p, q] of queues) {
    const keep = q.filter((m) => now - m.at < QUEUE_TTL_MS);
    queued -= q.length - keep.length;
    if (keep.length) queues.set(p, keep); else queues.delete(p);
  }
  for (const [p, o] of owners) if (now - o.at > OWNER_TTL_MS) owners.delete(p);
  for (const [p, r] of rate) if (now - r.t > RATE_WINDOW_MS) rate.delete(p);
  for (const [k, r] of ipRate) if (now - r.t > 60_000) ipRate.delete(k);
  places.tick(); acct.tick(); radar.tick(); esquema.tick(); grupos.tick(); saidas.tick(); apres.tick();
}, 20_000).unref();

panels = makePanels({ places, acct, json, bad, ipLimited });
donoApi = makeDono({ acct, places, json, bad, ipLimited });
server.keepAliveTimeout = 65_000;
if (require.main === module) {
  server.listen(PORT, HOST, () => console.log(`relay ouvindo em ${HOST}:${PORT}`));
}
process.on('SIGTERM', () => { places.save(); acct.save(); process.exit(0); });
module.exports = { server, stats, places, radar, topics, esquema, grupos, apres, acct, contatos, wpush };
