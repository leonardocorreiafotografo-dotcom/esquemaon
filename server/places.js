'use strict';
/*
 * Lugares e presença do EsquemaOn. Nada aqui identifica alguém para fora: só saem contagens em faixas e ondas sem números.
 *
 * Tipos de lugar:
 *   v  casa (estabelecimento): criada pelo QR do "Sou o lugar"; pode ser credenciada (dono com código de gerente)
 *   s  ponto avulso: criado por qualquer pessoa no mapa; entrada direta, sem QR; fica fixo depois que 2 outras pessoas entram
 *   a  área sem local definido: aglomeração calculada na hora, juntando quem está a até 100 m um do outro
 *
 * Presença: o app manda a posição do GPS com a precisão da leitura. Só conta leitura boa (até 60 m) e quem está a até
 * 100 m do centro do lugar.
 *
 * Contagem pública por lugar (quem está + quem está indo):
 *   0-3 sem número (lvl 0) · 4-9 "Poucas pessoas ainda" (lvl 1) · 10+ número (lvl 2). Áreas só aparecem com 4+.
 */
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const RADIUS_M = 100;              // raio de presença a partir do centro do lugar
const ENTER_M = 20;                // para entrar: dentro do retângulo do lugar ou a até 20 m da borda (GPS)
const LEAVE_M = 150;               // passou disso, saiu do lugar
const CREATE_M = 50;               // só cria um lugar quem está a até 50 m do ponto central dele
const IN_TTL_MS = 4 * 60_000;
const GO_TTL_MS = 60 * 60_000;
const CONFIRM_MS = 30 * 60_000;    // uma leitura boa de GPS vale por 30 min enquanto a posição continua perto
const SPOT_TTL_MS = 6 * 3600_000;  // ponto avulso que não ficou fixo some depois de 6 h sem ninguém
const FIXED_TTL_MS = 90 * 24 * 3600_000;
const FIX_JOINERS = 2;             // pessoas (além de quem criou) que precisam entrar para o ponto ficar fixo
const FEW_MIN = 4, NUM_MIN = 10;
const MAX_PLACES = 5000;
const HIST_EVERY_MS = 5 * 60_000;
const TZ = 'America/Sao_Paulo';

const PLACE_ID = /^[0-9a-f]{12}$/;
const PSEUDO = /^[0-9a-f]{8}$/;
const CELL = /^-?\d{1,3}\.\d{3}$/;

const cellId = (la, lo) => crypto.createHash('sha256').update(`EOCELL|${la}|${lo}`).digest('hex').slice(0, 12);
const sha = (s) => crypto.createHash('sha256').update(s).digest('hex');

function meters(a, b, c, d) {
  const r = Math.PI / 180, x = (c - a) * r, y = (d - b) * r * Math.cos(((a + c) / 2) * r);
  return Math.sqrt(x * x + y * y) * 6371000;
}
const okLat = (v) => Number.isFinite(v) && v >= -90 && v <= 90;
const okLng = (v) => Number.isFinite(v) && v >= -180 && v <= 180;

const fmt = new Intl.DateTimeFormat('en-US', { timeZone: TZ, weekday: 'short', hour: 'numeric', hour12: false });
const DOW = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };
function slot(ms) {
  const parts = Object.fromEntries(fmt.formatToParts(new Date(ms)).map((p) => [p.type, p.value]));
  return { dow: DOW[parts.weekday], h: parseInt(parts.hour, 10) % 24 };
}

function level(total) { return total >= NUM_MIN ? 2 : total >= FEW_MIN ? 1 : 0; }

function createPlaces(opts = {}) {
  const now = opts.now || (() => Date.now());
  const file = opts.dataDir ? path.join(opts.dataDir, 'places.json') : null;

  const places = new Map();   // id -> { id, k, n, lat, lng, at, fx, by, joiners:Set, owner, who: Map(p -> {s, at}) }
  const pos = new Map();      // apelido -> { lat, lng, at, id }   (só na memória, some em minutos)
  const going = new Map();    // apelido -> { id, at }             "estou indo" para um lugar ou área
  const hist = new Map();     // id -> { n, lat, lng, b: { "dow-h": [soma, amostras] } }
  const claims = [];          // pedidos de dono/gerente
  const reports = [];         // denúncias: { at, by, who, dv, why, id }  (sem nome real, só apelido da noite)
  // chave do painel do dono do app: vem de ADMIN_KEY (variável de ambiente) ou de um arquivo só do servidor (modo 600).
  // Nunca vai para o registro (journal) nem para o places.json.
  const keyFile = opts.dataDir ? path.join(opts.dataDir, 'admin.key') : null;
  let adminKey = opts.adminKey && String(opts.adminKey).length >= 16 ? String(opts.adminKey) : null;
  let legacyKey = null;
  let dirty = false;

  // ------------------------------------------------------------------ disco (só lugares, ondas e pedidos; nunca pessoas)
  function load() {
    if (!file) return;
    try {
      const j = JSON.parse(fs.readFileSync(file, 'utf8'));
      for (const p of j.places || []) places.set(p.id, { ...p, joiners: new Set(p.joiners || []), vao: new Set(p.vao || []), who: new Map() });
      for (const [id, h] of Object.entries(j.hist || {})) hist.set(id, h);
      for (const c of j.claims || []) claims.push(c);
      for (const r of j.reports || []) reports.push(r);
      legacyKey = j.adminKey || null;            // versões antigas guardavam a chave aqui: passa para o arquivo próprio
      if (legacyKey) dirty = true;
    } catch (_) { }
  }
  function save() {
    if (!file || !dirty) return;
    dirty = false;
    const keep = [...places.values()].filter((p) => p.fx || p.owner || p.acct || p.keep).map((p) => ({ ...p, joiners: [...p.joiners], vao: p.vao ? [...p.vao] : undefined, who: undefined }));
    const data = { places: keep, hist: Object.fromEntries(hist), claims, reports };
    try { fs.mkdirSync(path.dirname(file), { recursive: true }); fs.writeFileSync(file + '.tmp', JSON.stringify(data)); fs.renameSync(file + '.tmp', file); } catch (e) { console.error('places: não gravei', e.message); }
  }
  load();
  let keySource = 'ADMIN_KEY';
  if (!adminKey && keyFile) {
    try { adminKey = fs.readFileSync(keyFile, 'utf8').trim() || null; keySource = keyFile; } catch (_) { }
    if (!adminKey) {
      adminKey = legacyKey || crypto.randomBytes(18).toString('base64url');
      try { fs.mkdirSync(path.dirname(keyFile), { recursive: true }); fs.writeFileSync(keyFile, adminKey + '\n', { mode: 0o600 }); keySource = keyFile; }
      catch (e) { console.error('places: não gravei a chave do painel', e.message); keySource = 'memória (não gravada)'; }
    }
  }
  if (!adminKey) { adminKey = crypto.randomBytes(18).toString('base64url'); keySource = 'memória (sem pasta de dados)'; }
  save();
  if (!opts.quiet) console.log(`painel do dono do app: chave em ${keySource} (não é mostrada no registro)`);

  // Raio-base do lugar em metros (o círculo no mapa e a área para entrar). Quem decide é o plano (contas); sem plano, 10 m.
  let radFn = (pl) => pl.rad || (pl.owner ? 20 : 10);
  function setRadius(fn) { radFn = fn; }

  // ------------------------------------------------------------------ presença
  /** Conta como presença de verdade: GPS com precisão de até 60 m (g=1) nos últimos 30 min. */
  function confirmed(p, t) {
    const ps = pos.get(p);
    return !!(ps && ps.g && t - ps.at < CONFIRM_MS);
  }

  function setWho(id, p, s, t, pub = true) {
    for (const pl of places.values()) if (pl.id !== id) pl.who.delete(p);
    const pl = places.get(id); if (!pl) return;
    if (s === 'out') pl.who.delete(p); else pl.who.set(p, { s, at: t, pub });
  }

  /**
   * Presença de [p]. s: in | going | out. Posição em [x,y] (graus); [la,lo] = célula de 3 casas (áreas e destinos);
   * [g]=1 e [acc] = leitura de GPS boa (até 60 m). Devolve o código HTTP.
   */
  function here(p, id, s, q) {
    const t = now();
    const x = parseFloat(q.x), y = parseFloat(q.y);
    const hasPos = okLat(x) && okLng(y);
    // a validação é pelo GPS do celular (g=1 com precisão de até 60 m), no app e no PWA
    const gps = q.g === '1' && parseFloat(q.acc) <= 60;
    if (hasPos) pos.set(p, { id: pos.get(p)?.id || null, lat: x, lng: y, at: t, g: gps });

    if (s === 'out') { setWho(id, p, 'out', t); if (going.get(p)?.id === id) going.delete(p); const ps = pos.get(p); if (ps) ps.id = null; return 204; }

    let pl = places.get(id);
    if (!pl) {
      // área ou destino sem lugar: precisa da célula de 3 casas que gera o id
      if (!CELL.test(q.la || '') || !CELL.test(q.lo || '')) return 404;
      if (id !== cellId(q.la, q.lo)) return 400;
      const la = parseFloat(q.la), lo = parseFloat(q.lo);
      if (!okLat(la) || !okLng(lo)) return 400;
      if (s === 'going') { going.set(p, { id, at: t, lat: la, lng: lo }); return 204; }
      if (!hasPos) return 400;
      const ps = pos.get(p); ps.id = null;                 // solto: entra na área calculada
      setWho('', p, 'out', t);
      if (going.get(p)?.id === id) going.delete(p);
      return 204;
    }
    if (s === 'going') { going.set(p, { id, at: t, lat: pl.lat, lng: pl.lng }); return 204; }
    // s === 'in': só entra quem está dentro do lugar ou muito perto dele
    if (!hasPos) return 400;
    if (gap(pl, x, y) > ENTER_M) return 409;
    pos.get(p).id = id;
    setWho(id, p, 'in', t, q.v !== '0');                   // v=0: privado (só quem está dentro vê); o resto é público
    if (going.get(p)?.id === id) going.delete(p);
    pl.at = t;
    if (pl.k === 's' && p !== pl.by && !pl.joiners.has(sha(p)) && pl.joiners.size < 50) {
      pl.joiners.add(sha(p));
      if (!pl.fx && pl.joiners.size >= FIX_JOINERS) { pl.fx = true; dirty = true; }
    }
    return 204;
  }

  /** Quem conta como dentro de [pl] agora: visto há pouco, confirmado pelo GPS e a até 150 m. */
  function insideOf(pl, t) {
    let n = 0, pubN = 0;
    for (const [p, w] of pl.who) {
      const ps = pos.get(p);
      if (w.s !== 'in' || t - w.at > IN_TTL_MS || !ps || ps.id !== pl.id) { pl.who.delete(p); continue; }
      if (meters(ps.lat, ps.lng, pl.lat, pl.lng) > LEAVE_M) { pl.who.delete(p); ps.id = null; continue; }
      if (confirmed(p, t)) { n++; if (w.pub !== false) pubN++; }
    }
    pl.pg = n ? Math.round((pubN / n) * 10) * 10 : 100;     // só o percentual, arredondado de 10 em 10: nunca quem é quem
    return n;
  }

  function goingTo(id, t) {
    let n = 0;
    for (const [p, g] of going) { if (t - g.at > GO_TTL_MS) { going.delete(p); continue; } if (g.id === id) n++; }
    return n;
  }

  /** Áreas sem lugar: junta quem está solto e a até 100 m um do outro (grupos gulosos, do mais cheio para o menor). */
  function areas(t) {
    const loose = [];
    for (const [p, ps] of pos) {
      if (t - ps.at > IN_TTL_MS) { pos.delete(p); continue; }
      if (!ps.id && confirmed(p, t)) loose.push(ps);
    }
    const used = new Set(); const out = [];
    const near = loose.map((a) => loose.filter((b) => meters(a.lat, a.lng, b.lat, b.lng) <= RADIUS_M).length);
    const order = loose.map((_, i) => i).sort((i, j) => near[j] - near[i]);
    for (const i of order) {
      if (used.has(i)) continue;
      const a = loose[i];
      const members = loose.map((b, j) => j).filter((j) => !used.has(j) && meters(a.lat, a.lng, loose[j].lat, loose[j].lng) <= RADIUS_M);
      members.forEach((j) => used.add(j));
      const lat = members.reduce((s, j) => s + loose[j].lat, 0) / members.length;
      const lng = members.reduce((s, j) => s + loose[j].lng, 0) / members.length;
      const la = lat.toFixed(3), lo = lng.toFixed(3);
      out.push({ id: cellId(la, lo), k: 'a', n: 'Área', lat: +la, lng: +lo, inn: members.length, go: 0 });
    }
    // quem está indo para uma célula soma na área mais perto (até 100 m); senão vira uma área só de quem está indo
    for (const [p, g] of going) {
      if (t - g.at > GO_TTL_MS || places.has(g.id)) continue;
      const a = out.find((o) => meters(o.lat, o.lng, g.lat, g.lng) <= RADIUS_M);
      if (a) a.go++; else out.push({ id: g.id, k: 'a', n: 'Área', lat: g.lat, lng: g.lng, inn: 0, go: 1 });
    }
    // várias pessoas indo para a mesma célula viram uma área só
    const merged = new Map();
    for (const a of out) { const m = merged.get(a.id); if (m) { m.inn += a.inn; m.go += a.go; } else merged.set(a.id, a); }
    return [...merged.values()];
  }

  // ------------------------------------------------------------------ lugares
  function reg(p, id, lat, lng, n, owner) {
    if (!PLACE_ID.test(id || '') || !okLat(lat) || !okLng(lng) || !n) return 400;
    let pl = places.get(id);
    if (!pl) {
      if (places.size >= MAX_PLACES) return 503;
      pl = { id, k: 'v', fx: false, by: p, joiners: new Set(), who: new Map() }; places.set(id, pl);
    }
    if ((pl.owner || pl.acct || pl.n) && !owner) { pl.at = now(); return 204; }   // quem passa por aqui não renomeia nem muda de lugar: só o dono ou gerente
    pl.n = String(n).slice(0, 40); pl.lat = Math.round(lat * 1e5) / 1e5; pl.lng = Math.round(lng * 1e5) / 1e5; pl.at = now();
    dirty = true;
    return 204;
  }

  /** O dono cadastra o próprio lugar pelo painel (nome e posição certos); fica esperando a conferência. */
  /** Festa com data: de [from] até [until] (ms). Sem data, deixa de ser festa. */
  function setEvent(id, from, until) {
    const pl = places.get(id); if (!pl) return 404;
    if (from == null) { delete pl.ev; dirty = true; return 204; }
    pl.ev = { ...(pl.ev || {}), from, until }; if (!pl.vao) pl.vao = new Set(); dirty = true; return 204;
  }
  /** "Vou nessa festa": entra na contagem de quem vai (só um número, sem quem é). [on] false desmarca. */
  function rsvp(p, id, on) {
    const pl = places.get(id); if (!pl || !pl.ev) return 404;
    if (now() > pl.ev.until) return 410;
    if (!pl.vao) pl.vao = new Set(); const k = sha(p).slice(0, 20);
    if (on === false) { pl.vao.delete(k); dirty = true; return 204; }
    if (pl.vao.size >= 20000) return 503;
    let mine = 0; for (const q of places.values()) if (q.vao && q.vao.has(k)) mine++; if (mine >= 20 && !pl.vao.has(k)) return 429;
    pl.vao.add(k); dirty = true; return 204;
  }
  function going1(p) { const g = going.get(p); return g && now() - g.at <= GO_TTL_MS ? g.id : null; }

  function addVenue(n, lat, lng, by, extra) {
    if (!okLat(lat) || !okLng(lng) || !n) return { code: 400 };
    for (const pl of places.values()) if (meters(lat, lng, pl.lat, pl.lng) < 25) return { code: 409, id: null };
    if (places.size >= MAX_PLACES) return { code: 503 };
    const id = crypto.randomBytes(6).toString('hex');
    places.set(id, { id, k: 'v', n: String(n).slice(0, 40), lat: Math.round(lat * 1e5) / 1e5, lng: Math.round(lng * 1e5) / 1e5, at: now(), fx: false, keep: true, by, joiners: new Set(), vao: new Set(), who: new Map(), ...(extra || {}) });
    dirty = true; return { code: 200, id };
  }

  /** Ponto avulso criado no mapa por qualquer pessoa. Não pode nascer em cima de outro lugar. */
  function spot(p, lat, lng, n, x, y) {
    if (!okLat(lat) || !okLng(lng) || !n) return { code: 400 };
    // só nasce com quem está ao lado: a até 50 m do ponto central (com folga do GPS)
    if (!okLat(x) || !okLng(y)) return { code: 400 };
    if (meters(x, y, lat, lng) > CREATE_M + 10) return { code: 403 };
    for (const pl of places.values()) if (meters(lat, lng, pl.lat, pl.lng) < 40) return { code: 409, id: pl.id };
    if (places.size >= MAX_PLACES) return { code: 503 };
    const mine = [...places.values()].filter((pl) => pl.by === p && pl.k === 's' && !pl.fx).length;
    if (mine >= 3) return { code: 429 };
    const id = crypto.randomBytes(6).toString('hex');
    places.set(id, { id, k: 's', n: String(n).slice(0, 40), lat: Math.round(lat * 1e5) / 1e5, lng: Math.round(lng * 1e5) / 1e5, at: now(), fx: false, by: p, joiners: new Set(), who: new Map() });
    return { code: 200, id };
  }

  function list(lat, lng, rKm) {
    const t = now(); const out = [];
    for (const [id, pl] of places) {
      const ttl = pl.fx ? FIXED_TTL_MS : SPOT_TTL_MS;
      if (t - pl.at > ttl && pl.who.size === 0 && !pl.owner && !pl.acct && !pl.keep) { places.delete(id); dirty = true; continue; }
      if (meters(lat, lng, pl.lat, pl.lng) > rKm * 1000) continue;
      const inn = insideOf(pl, t), go = goingTo(id, t);
      const o = pub(pl.id, pl.k, pl.n, pl.lat, pl.lng, inn, go, pl.fx, !!(pl.owner || pl.acct), pl.pg ?? 100, pl.w, pl.h, pl.a);
      o.r = radFn(pl);
      if (pl.ev) { o.ev = pl.ev; o.vao = pl.vao ? pl.vao.size : 0; }   // festa com data: quantos programaram a ida pelo app
      out.push(o);
    }
    for (const a of areas(t)) {
      if (a.inn + a.go < FEW_MIN) continue;                  // área com menos de 4 pessoas não aparece
      if (meters(lat, lng, a.lat, a.lng) > rKm * 1000) continue;
      out.push(pub(a.id, 'a', a.n, a.lat, a.lng, a.inn, a.go, false, false, 100));
    }
    return out;
  }

  function pub(id, k, n, lat, lng, inn, go, fx, cred, pg, w, h, a) {
    const lvl = level(inn + go);
    const o = { id, k, n, lat, lng, lvl, fx, cred };
    if (lvl >= 1) o.pg = pg;                                 // 4+ pessoas: dá para pintar bolinhas verdes (público) e vermelhas (privado)
    if (k !== 'a') { o.w = w || (k === 's' ? 24 : 40); o.h = h || (k === 's' ? 16 : 28); if (a) o.a = a; }
    if (lvl === 2) { o.in = inn; o.go = go; }
    return o;
  }

  // ------------------------------------------------------------------ ondas de movimento (média por dia da semana e hora)
  let lastHist = 0;
  function sample() {
    const t = now(); if (t - lastHist < HIST_EVERY_MS) return; lastHist = t;
    const { dow, h } = slot(t); const key = `${dow}-${h}`;
    const add = (id, n, lat, lng, k, count) => {
      let e = hist.get(id); if (!e) { e = { n, lat, lng, k, b: {} }; hist.set(id, e); }
      const b = e.b[key] || [0, 0]; b[0] += count; b[1] += 1; e.b[key] = b; e.at = t;
    };
    for (const pl of places.values()) add(pl.id, pl.n, pl.lat, pl.lng, pl.k, insideOf(pl, t));
    for (const a of areas(t)) if (a.inn >= FEW_MIN) add(a.id, a.n, a.lat, a.lng, 'a', a.inn);
    for (const [id, e] of hist) if (t - (e.at || 0) > FIXED_TTL_MS) hist.delete(id);
    dirty = true;
  }

  /** Média por hora (0-23) do dia da semana [dow]; null onde ainda não há amostra. */
  function averages(id, dow) {
    const e = hist.get(id); if (!e) return null;
    return Array.from({ length: 24 }, (_, h) => { const b = e.b[`${dow}-${h}`]; return b ? b[0] / b[1] : null; });
  }

  /** Onda pública: 24 valores de 0 a 1, sem nenhuma quantidade. */
  function wave(id, dow) {
    const d = dow ?? slot(now()).dow;
    const a = averages(id, d); if (!a) return null;
    const max = Math.max(0, ...a.filter((v) => v != null));
    return a.map((v) => (v == null || max === 0 ? 0 : Math.round((v / max) * 100) / 100));
  }

  // ------------------------------------------------------------------ dono, gerente e credenciamento
  function claim(p, id, who, contact) {
    const pl = places.get(id); if (!pl || pl.k === 'a') return 404;
    if (pl.owner) return 409;
    const c = { cid: crypto.randomBytes(5).toString('hex'), id, n: pl.n, who: String(who || '').slice(0, 60), contact: String(contact || '').slice(0, 80), at: now(), st: 'novo' };
    if (!c.contact) return 400;
    if (claims.filter((x) => x.st === 'novo').length > 500) return 503;
    claims.push(c); dirty = true;
    return 204;
  }

  function isAdmin(k) { return typeof k === 'string' && k.length > 10 && crypto.timingSafeEqual(Buffer.from(sha(k)), Buffer.from(sha(adminKey))); }

  /** O dono do app aprova (depois de receber o pagamento): o lugar vira credenciado e nasce o código do gerente. */
  function approve(cid) {
    const c = claims.find((x) => x.cid === cid); if (!c) return null;
    const pl = places.get(c.id); if (!pl) return null;
    const code = crypto.randomBytes(9).toString('base64url');
    pl.owner = sha(code); pl.k = 'v'; pl.fx = true; c.st = 'aprovado'; dirty = true;
    return { id: pl.id, code };
  }
  function reject(cid) { const c = claims.find((x) => x.cid === cid); if (!c) return false; c.st = 'recusado'; dirty = true; return true; }

  function managerOk(id, code) { const pl = places.get(id); return !!(pl && pl.owner && code && sha(code) === pl.owner); }

  /** Painel do gerente: números de verdade do próprio lugar (agora, médias por hora de cada dia, quem está indo). */
  function stats(id) {
    const pl = places.get(id); if (!pl) return null;
    const t = now();
    const days = Array.from({ length: 7 }, (_, d) => averages(id, d) || Array(24).fill(null));
    return { id, n: pl.n, lat: pl.lat, lng: pl.lng, agora: insideOf(pl, t), indo: goingTo(id, t), dias: days, hoje: slot(t).dow, entradasAvulso: pl.joiners.size };
  }

  function rename(id, n, lat, lng) {
    const pl = places.get(id); if (!pl) return 404;
    if (n) pl.n = String(n).slice(0, 40);
    if (okLat(lat) && okLng(lng)) { pl.lat = Math.round(lat * 1e5) / 1e5; pl.lng = Math.round(lng * 1e5) / 1e5; }
    dirty = true; return 204;
  }

  /** Os quatro cantos do retângulo de [pl] em metros (leste, norte) a partir de [ref]; [a] em graus, anti-horário a partir do leste. */
  /** Distância em metros de (x, y) até o retângulo do lugar (0 = dentro). */
  function gap(pl, x, y) {
    if (pl.k !== 'a') return Math.max(0, meters(x, y, pl.lat, pl.lng) - radFn(pl));   // círculo: distância até a borda
    const w = pl.w || (pl.k === 's' ? 24 : 40), h = pl.h || (pl.k === 's' ? 16 : 28);
    const e = (y - pl.lng) * 111320 * Math.cos(((x + pl.lat) / 2) * Math.PI / 180), n = (x - pl.lat) * 111320;
    const r = (-(pl.a || 0) * Math.PI) / 180, c = Math.cos(r), sn = Math.sin(r);
    const u = e * c - n * sn, v = e * sn + n * c;                   // no sistema do retângulo (sem giro)
    return Math.hypot(Math.max(0, Math.abs(u) - w / 2), Math.max(0, Math.abs(v) - h / 2));
  }
  function corners(pl, ref, w, h, a) {
    const dx = (pl.lng - ref.lng) * 111320 * Math.cos(((pl.lat + ref.lat) / 2) * Math.PI / 180), dy = (pl.lat - ref.lat) * 111320;
    const r = ((a || 0) * Math.PI) / 180, c = Math.cos(r), s = Math.sin(r);
    return [[-1, -1], [1, -1], [1, 1], [-1, 1]].map(([i, j]) => { const x = i * w / 2, y = j * h / 2; return [dx + x * c - y * s, dy + x * s + y * c]; });
  }
  /** Dois retângulos girados se tocam? (eixos separadores) */
  function overlap(A, B) {
    for (const poly of [A, B]) {
      for (let i = 0; i < 4; i++) {
        const [x1, y1] = poly[i], [x2, y2] = poly[(i + 1) % 4]; const nx = y1 - y2, ny = x2 - x1;
        const pa = A.map(([x, y]) => x * nx + y * ny), pb = B.map(([x, y]) => x * nx + y * ny);
        if (Math.max(...pa) < Math.min(...pb) || Math.max(...pb) < Math.min(...pa)) return false;
      }
    }
    return true;
  }
  /** Gerente ajusta o tamanho e o giro do retângulo do lugar. 8 a 200 m; não pode invadir outro lugar credenciado. */
  function shape(id, w, h, a) {
    const pl = places.get(id); if (!pl) return 404;
    w = Number(w); h = Number(h); a = Number(a || 0);
    if (!Number.isFinite(w) || !Number.isFinite(h) || !Number.isFinite(a)) return 400;
    w = Math.round(Math.min(200, Math.max(8, w)) * 10) / 10; h = Math.round(Math.min(200, Math.max(8, h)) * 10) / 10;
    a = Math.round((((a % 360) + 540) % 360 - 180) * 10) / 10;
    const mine = corners(pl, pl, w, h, a);
    for (const o of places.values()) {
      if (o.id === id || !o.owner || o.k === 'a') continue;
      if (meters(pl.lat, pl.lng, o.lat, o.lng) > 500) continue;
      if (overlap(mine, corners(o, pl, o.w || 40, o.h || 28, o.a || 0))) return 409;
    }
    pl.w = w; pl.h = h; pl.a = a; dirty = true; return 204;
  }

  function tick() {
    const t = now();
    for (const [p, g] of going) if (t - g.at > GO_TTL_MS) going.delete(p);
    sample(); save();
  }

  const WHY = ['assedio', 'insistente', 'falso'];
  function report(by, who, dv, why, id) {
    if (!by || !who || !WHY.includes(why)) return 400;
    const t = now(); const day = t - 24 * 3600_000;
    if (reports.filter((r) => r.by === by && r.at > day).length >= 5) return 429;
    reports.push({ at: t, by: String(by).slice(0, 24), who: String(who).slice(0, 24), dv: String(dv || '').slice(0, 16), why, id: String(id || '').slice(0, 40) });
    while (reports.length > 500) reports.shift();
    dirty = true; return 204;
  }

  return {
    report, reports: () => reports.slice(-200).reverse(),
    here, reg, spot, addVenue, setEvent, rsvp, going: going1, setRadius, radius: (pl) => radFn(pl), all: () => places.values(), touch: () => { dirty = true; }, list, wave, claim, approve, reject, isAdmin, managerOk, stats, rename, shape, tick, save,
    claims: () => claims.slice(-200).reverse(), adminKey: () => adminKey, get: (id) => places.get(id),
    _sample: () => { lastHist = 0; sample(); },
  };
}

module.exports = { createPlaces, cellId, meters, RADIUS_M, ENTER_M, FEW_MIN, NUM_MIN, FIX_JOINERS };
