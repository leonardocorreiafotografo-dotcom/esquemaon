'use strict';
/*
 * Contas de donos de lugar: e-mail, usuário e senha. Nada de pessoas do radar aqui.
 *   - senha: guardada só como hash (scrypt com sal próprio); a sessão é um código aleatório, guardado só como hash
 *   - dono: reivindica um lugar (o dono do app confere e aprova), corrige nome e posição, escolhe o plano, define a marca,
 *           cria logins de gerente
 *   - gerente: corrige nome e posição, cuida da marca e vê o movimento; não mexe em plano nem em equipe
 *   - plano mensal: "pago até" por lugar; o pagamento é registrado pelo dono do app (cobrança por fora, por enquanto)
 *   - marca (cor, logo e marca d'água no mapa): só com plano que inclui marca, ativo; a logo só aparece depois de aprovada
 * Tudo vai para STATE_DIRECTORY/accounts.json (sem pasta de dados, fica só na memória).
 */
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { cleanName } = require('./words.js');

const DAY = 86400_000;
const GRACE_MS = 3 * DAY;               // tolerância depois de vencer
const SESSION_MS = 30 * DAY;
const MAX_LOGO = 120 * 1024;            // bytes da imagem
const PLACE_ID = /^[0-9a-f]{12}$/;

/** Planos (valores de exemplo: o dono do app ajusta aqui). */
const PLANS = [
  { id: 'presenca', n: 'Presença', preco: 49, per: 'mês', raios: [20], itens: ['Lugar verificado no mapa', 'Círculo de 20 m de raio (cresce com quem entra)', 'Corrigir nome e localização', 'Painel de movimento (pessoas por hora)', 'Kit de divulgação (cartaz com QR)', 'Logins de gerente'] },
  { id: 'marca', n: 'Marca', preco: 99, per: 'mês', raios: [20, 30], itens: ['Tudo do Presença', 'Raio de 20 ou 30 m', 'Cor própria no mapa', 'Logo e marca d’água no fundo do lugar', 'Destaque no mapa'], marca: true },
  { id: 'completo', n: 'Completo', preco: 199, per: 'mês', raios: [20, 30, 40, 50], itens: ['Tudo da Marca', 'Raio de 20, 30, 40 ou 50 m', 'Relatórios completos', 'QR da noite renovável (só entra quem está na festa)', 'Suporte direto'], marca: true, rel: true },
  { id: 'festa', n: 'Festa única', preco: 149, per: 'festa', raios: [20, 30, 40, 50], unica: true, itens: ['Uma festa com data ou período (até 7 dias)', 'Raio de 20 a 50 m', 'Cor, logo e marca d’água', 'Aparece no mapa antes, com a data', 'Quem usa o app programa a ida: você vê quantos vão', 'Kit de divulgação (cartaz e stories com QR)'], marca: true },
];
const BASE_R = 10;                      // lugar sem plano: 10 m de raio
const MAX_EV_MS = 7 * DAY, AHEAD_MS = 180 * DAY;
const plan = (id) => PLANS.find((p) => p.id === id);

function createAccounts(opts = {}) {
  const now = opts.now || (() => Date.now());
  const places = opts.places;
  const file = opts.dataDir ? path.join(opts.dataDir, 'accounts.json') : null;
  const users = new Map();      // id -> { id, email, user, salt, hash, role, owner, ids:[], at }
  const sess = new Map();       // sha(token) -> { uid, exp }
  const subs = new Map();       // placeId -> { plan, until, want }
  const brand = new Map();      // placeId -> { col, logo (data URL), mime, ok, rad }
  const claims = [];            // { cid, uid, id, n, contact, at, st }
  const fails = new Map();      // login -> { n, until }
  let dirty = false;

  const sha = (s) => crypto.createHash('sha256').update(String(s)).digest('hex');
  const hashPw = (pw, salt) => crypto.scryptSync(String(pw), salt, 64).toString('hex');

  function load() {
    if (!file) return;
    try {
      const j = JSON.parse(fs.readFileSync(file, 'utf8'));
      for (const u of j.users || []) users.set(u.id, u);
      for (const [k, v] of Object.entries(j.sess || {})) if (v.exp > now()) sess.set(k, v);
      for (const [k, v] of Object.entries(j.subs || {})) subs.set(k, v);
      for (const [k, v] of Object.entries(j.brand || {})) brand.set(k, v);
      for (const c of j.claims || []) claims.push(c);
    } catch (_) { }
  }
  function save() {
    if (!file || !dirty) return; dirty = false;
    const data = { users: [...users.values()], sess: Object.fromEntries(sess), subs: Object.fromEntries(subs), brand: Object.fromEntries(brand), claims };
    try { fs.mkdirSync(path.dirname(file), { recursive: true }); fs.writeFileSync(file + '.tmp', JSON.stringify(data), { mode: 0o600 }); fs.renameSync(file + '.tmp', file); }
    catch (e) { console.error('contas: não gravei', e.message); }
  }
  load();

  // ------------------------------------------------------------------ cadastro e entrada
  const okEmail = (e) => typeof e === 'string' && e.length <= 80 && /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(e);
  const okUser = (u) => typeof u === 'string' && /^[a-z0-9_.]{3,24}$/.test(u);
  const okPass = (p) => typeof p === 'string' && p.length >= 8 && p.length <= 100;

  function open(u) {
    const token = crypto.randomBytes(24).toString('base64url');
    sess.set(sha(token), { uid: u.id, exp: now() + SESSION_MS }); dirty = true;
    return token;
  }

  /** Cria a conta de dono. Erros: 'email' | 'usuario' | 'senha' | 'existe'. */
  function register({ email, user, pass }) {
    email = String(email || '').trim().toLowerCase(); user = String(user || '').trim().toLowerCase();
    if (!okEmail(email)) return { err: 'email' };
    if (!okUser(user)) return { err: 'usuario' };
    if (!okPass(pass)) return { err: 'senha' };
    if (users.size >= 20000) return { err: 'cheio' };
    for (const u of users.values()) if (u.email === email || u.user === user) return { err: 'existe' };
    const salt = crypto.randomBytes(16).toString('hex');
    const u = { id: crypto.randomBytes(6).toString('hex'), email, user, salt, hash: hashPw(pass, salt), role: 'dono', ids: [], at: now() };
    users.set(u.id, u); dirty = true;
    return { token: open(u), me: who(u) };
  }

  /** Entra com usuário ou e-mail. Depois de 5 erros seguidos, espera 10 minutos. */
  function login(name, pass) {
    const k = String(name || '').trim().toLowerCase(); const f = fails.get(k);
    if (f && f.until > now()) return { err: 'espere' };
    const u = [...users.values()].find((x) => x.user === k || x.email === k);
    const good = u && typeof pass === 'string' && pass.length <= 100 && crypto.timingSafeEqual(Buffer.from(hashPw(pass, u.salt), 'hex'), Buffer.from(u.hash, 'hex'));
    if (!good) {
      if (!u) hashPw('x', 'y');                                       // gasta o mesmo tempo com usuário que não existe
      const n = (f && !(f.until && f.until <= now()) ? f.n : 0) + 1; fails.set(k, { n, until: n >= 5 ? now() + 10 * 60_000 : 0 });
      return { err: 'dados' };
    }
    fails.delete(k);
    return { token: open(u), me: who(u) };
  }

  function userOf(token) {
    if (typeof token !== 'string' || token.length < 20) return null;
    const s = sess.get(sha(token)); if (!s || s.exp < now()) return null;
    return users.get(s.uid) || null;
  }
  function logout(token) { if (sess.delete(sha(token))) dirty = true; }
  const who = (u) => ({ user: u.user, email: u.email, role: u.role });

  // ------------------------------------------------------------------ lugares do usuário
  const ownerOf = (u) => (u.role === 'gerente' ? users.get(u.owner) : u);
  /** Lugares que a conta pode mexer: os aprovados do dono (o gerente, só os que o dono liberou). */
  function placeIds(u) {
    const o = ownerOf(u); if (!o) return [];
    const mine = [...places.all()].filter((p) => p.acct === o.id).map((p) => p.id);
    return u.role === 'gerente' ? mine.filter((id) => (u.ids || []).includes(id)) : mine;
  }
  const canEdit = (u, id) => placeIds(u).includes(id);

  /** Reivindicar um lugar que já está no mapa: o dono do app confere e aprova. */
  function claimPlace(u, id, contact) {
    if (u.role !== 'dono') return 403;
    const pl = places.get(id); if (!pl || pl.k === 'a') return 404;
    contact = String(contact || '').trim().slice(0, 100); if (contact.length < 6) return 400;
    if (pl.acct) return 409;
    if (claims.some((c) => c.id === id && c.st === 'novo')) return 409;
    if (claims.filter((c) => c.uid === u.id && c.st === 'novo').length >= 5) return 429;
    claims.push({ cid: crypto.randomBytes(5).toString('hex'), uid: u.id, id, n: pl.n, contact, at: now(), st: 'novo' }); dirty = true;
    return 204;
  }
  /** O dono cadastra o próprio lugar (nome e posição certos): nasce no mapa e já fica esperando a conferência. */
  function addPlace(u, name, lat, lng, contact, ev) {
    if (u.role !== 'dono') return { code: 403 };
    const nm = cleanName(name, 5); if (!nm.ok) return { code: 400, why: nm.why };
    if (String(contact || '').trim().length < 6) return { code: 400, why: 'contato_falta' };
    if (ev && !okPeriod(ev.from, ev.until)) return { code: 400, why: 'periodo' };
    const r = places.addVenue(nm.name, lat, lng, 'acct:' + u.id, ev ? { party: true, ev: { from: ev.from, until: ev.until } } : null); if (!r.id) return { code: r.code || 400 };
    const c = claimPlace(u, r.id, contact); if (c !== 204) return { code: c };
    if (ev) { const s = subs.get(r.id) || {}; s.want = 'festa'; subs.set(r.id, s); dirty = true; }
    return { code: 200, id: r.id };
  }

  function approveClaim(cid) {
    const c = claims.find((x) => x.cid === cid && x.st === 'novo'); if (!c) return null;
    const pl = places.get(c.id); if (!pl) return null;
    pl.acct = c.uid; pl.k = 'v'; pl.fx = true; pl.at = now(); c.st = 'aprovado'; dirty = true; places.touch();
    return { id: pl.id };
  }
  function rejectClaim(cid) { const c = claims.find((x) => x.cid === cid && x.st === 'novo'); if (!c) return false; c.st = 'recusado'; dirty = true; return true; }

  /** Corrige nome e posição (dono ou gerente do lugar). Nome com até 5 palavras e o mesmo filtro. */
  function edit(u, id, name, lat, lng) {
    if (!canEdit(u, id)) return { code: 403 };
    let n; if (name != null && name !== '') { const nm = cleanName(name, 5); if (!nm.ok) return { code: 400, why: nm.why }; n = nm.name; }
    const code = places.rename(id, n, lat, lng); return { code };
  }

  // ------------------------------------------------------------------ plano e pagamento
  function sub(id) {
    const s = subs.get(id) || {}; const t = now();
    const active = !!(s.until && s.until > t), grace = !active && !(plan(s.plan) || {}).unica && !!(s.until && s.until + GRACE_MS > t);   // festa não tem tolerância
    return { plan: s.plan || null, until: s.until || 0, want: s.want || null, active, grace, st: active ? 'ativo' : grace ? 'tolerancia' : s.until ? 'vencido' : s.want ? 'aguardando' : 'sem plano' };
  }
  /** Plano ativo (ou na tolerância) do lugar, ou null. */
  const planOf = (id) => { const s = sub(id); return (s.active || s.grace) && s.plan ? plan(s.plan) : null; };

  function choosePlan(u, id, pid, ev) {
    if (u.role !== 'dono') return 403;
    if (!canEdit(u, id)) return 403; const p = plan(pid); if (!p) return 400;
    if (p.unica) { if (!ev || !okPeriod(ev.from, ev.until)) return 400; places.setEvent(id, ev.from, ev.until); }
    const s = subs.get(id) || {}; s.want = pid; subs.set(id, s); dirty = true; return 204;
  }
  /** O dono do app registrou um pagamento: o plano vale por mais [dias] dias (a partir de hoje ou do fim do período atual). */
  function markPaid(id, pid, days = 30) {
    const pl = places.get(id); if (!pl || !pl.acct) return false;
    const s = subs.get(id) || {}; const p = plan(pid || s.want || s.plan); if (!p) return false;
    if (p.unica) {                                                   // festa: vale do pagamento até 6 h depois do fim
      if (!pl.ev) return false; s.plan = p.id; s.until = pl.ev.until + 6 * 3600_000; s.want = null; subs.set(id, s); dirty = true; return true;
    }
    const base = s.until && s.until > now() && s.plan === p.id ? s.until : now();
    s.plan = p.id; s.until = base + Math.max(1, Math.min(366, days)) * DAY; s.want = null; subs.set(id, s); dirty = true; return true;
  }

  // ------------------------------------------------------------------ tamanho e faixa do lugar
  /** Raio-base do lugar (m): o escolhido, se o plano ativo permite; senão o menor do plano; sem plano, 10 m. */
  function radiusOf(pl) {
    if (!pl.acct) return pl.owner ? 20 : BASE_R;
    const p = planOf(pl.id); if (!p) return BASE_R;
    const want = (brand.get(pl.id) || {}).rad; return p.raios.includes(want) ? want : p.raios[0];
  }
  /** 0 = lugar básico (branco), 1 = verificado com plano, 2 = com marca. */
  function tierOf(pl) { if (!pl.acct) return pl.owner ? 1 : 0; const p = planOf(pl.id); return !p ? 0 : p.marca ? 2 : 1; }
  /** Festa nova (lugar criado só para ela) só aparece no mapa com o plano pago. */
  function visible(pl) { return !pl.party || !!planOf(pl.id); }
  function setRad(u, id, r) {
    if (!canEdit(u, id)) return 403; const p = planOf(id); if (!p) return 402; r = parseInt(r, 10); if (!p.raios.includes(r)) return 400;
    const b = brand.get(id) || { ok: false }; b.rad = r; brand.set(id, b); dirty = true; return 204;
  }
  /** Período da festa: começa em até 180 dias, dura até 7 dias. */
  function okPeriod(from, until) { const t = now(); return Number.isFinite(from) && Number.isFinite(until) && from >= t - 3600_000 && from <= t + AHEAD_MS && until > from && until - from <= MAX_EV_MS; }

  // ------------------------------------------------------------------ marca
  const HEX = /^#[0-9a-fA-F]{6}$/;
  function setBrand(u, id, col, logo) {
    if (!canEdit(u, id)) return { code: 403 };
    const p = planOf(id); if (!p || !p.marca) return { code: 402 };
    const b = brand.get(id) || { ok: false };
    if (col != null && col !== '') { if (!HEX.test(col)) return { code: 400 }; b.col = col.toLowerCase(); }
    if (logo === null) { delete b.logo; delete b.mime; b.ok = false; }
    else if (typeof logo === 'string') {
      const m = logo.match(/^data:(image\/(?:png|jpeg|webp));base64,([A-Za-z0-9+/=]+)$/); if (!m) return { code: 400 };
      const buf = Buffer.from(m[2], 'base64'); if (!buf.length || buf.length > MAX_LOGO) return { code: 413 };
      const ok = (m[1] === 'image/png' && buf.slice(0, 4).toString('hex') === '89504e47') || (m[1] === 'image/jpeg' && buf.slice(0, 2).toString('hex') === 'ffd8') || (m[1] === 'image/webp' && buf.slice(0, 4).toString() === 'RIFF');
      if (!ok) return { code: 400 };
      b.logo = m[2]; b.mime = m[1]; b.ok = false;                      // nova logo: espera o dono do app aprovar
    }
    brand.set(id, b); dirty = true; return { code: 204 };
  }
  function approveLogo(id, ok) { const b = brand.get(id); if (!b || !b.logo) return false; b.ok = !!ok; dirty = true; return true; }
  /** Marca que aparece para todo mundo: só com plano de marca ativo. */
  function brandOf(id) {
    const p = planOf(id); if (!p || !p.marca) return null; const b = brand.get(id); if (!b) return null;
    const o = {}; if (b.col) o.col = b.col; if (b.logo && b.ok) o.lg = 1; return o.col || o.lg ? o : null;
  }
  function logo(id) { const p = planOf(id); const b = brand.get(id); if (!p || !p.marca || !b || !b.logo || !b.ok) return null; return { mime: b.mime, buf: Buffer.from(b.logo, 'base64') }; }

  // ------------------------------------------------------------------ equipe (gerentes)
  function addStaff(u, { user, pass, email, ids }) {
    if (u.role !== 'dono') return { err: 'permissao' };
    user = String(user || '').trim().toLowerCase(); if (!okUser(user)) return { err: 'usuario' }; if (!okPass(pass)) return { err: 'senha' };
    email = String(email || '').trim().toLowerCase(); if (email && !okEmail(email)) return { err: 'email' };
    if ([...users.values()].filter((x) => x.owner === u.id).length >= 10) return { err: 'limite' };
    for (const x of users.values()) if (x.user === user || (email && x.email === email)) return { err: 'existe' };
    const mine = placeIds(u); const sel = (Array.isArray(ids) ? ids : []).filter((i) => mine.includes(i));
    const salt = crypto.randomBytes(16).toString('hex');
    const g = { id: crypto.randomBytes(6).toString('hex'), email: email || `${user}@gerente.local`, user, salt, hash: hashPw(pass, salt), role: 'gerente', owner: u.id, ids: sel.length ? sel : mine, at: now() };
    users.set(g.id, g); dirty = true; return { ok: true };
  }
  const staff = (u) => (u.role !== 'dono' ? [] : [...users.values()].filter((x) => x.owner === u.id).map((x) => ({ user: x.user, ids: x.ids })));
  function removeStaff(u, user) {
    if (u.role !== 'dono') return false; const g = [...users.values()].find((x) => x.owner === u.id && x.user === user); if (!g) return false;
    users.delete(g.id); for (const [k, v] of sess) if (v.uid === g.id) sess.delete(k); dirty = true; return true;
  }

  // ------------------------------------------------------------------ visão para o painel
  function overview(u) {
    const ids = placeIds(u);
    const mine = ids.map((id) => { const pl = places.get(id); const b = brand.get(id) || {}; return { id, n: pl.n, lat: pl.lat, lng: pl.lng, st: 'verificado', sub: sub(id), rad: radiusOf(pl), ev: pl.ev || null, festa: !!pl.party, vao: pl.vao ? pl.vao.size : 0, marca: { col: b.col || null, logo: !!b.logo, ok: !!b.ok } }; });
    const pend = u.role === 'dono' ? claims.filter((c) => c.uid === u.id && c.st === 'novo').map((c) => ({ id: c.id, n: c.n, st: 'pendente' })) : [];
    return { me: who(u), places: [...mine, ...pend], planos: PLANS, equipe: staff(u) };
  }
  /** Busca por nome entre os lugares do mapa (só para reivindicar): sem posição exata de ninguém. */
  function search(q) {
    q = String(q || '').trim().toLowerCase(); if (q.length < 2) return [];
    return [...places.all()].filter((p) => p.k !== 'a' && p.n && p.n.toLowerCase().includes(q)).slice(0, 12).map((p) => ({ id: p.id, n: p.n, lat: p.lat, lng: p.lng, livre: !p.acct && !claims.some((c) => c.id === p.id && c.st === 'novo') }));
  }
  /** Para o painel do dono do app. */
  function adminView() {
    const email = (uid) => (users.get(uid) || {}).email || '?';
    return {
      claims: claims.slice(-100).reverse().map((c) => ({ ...c, email: email(c.uid), user: (users.get(c.uid) || {}).user })),
      pagar: [...subs.entries()].filter(([, s]) => s.want).map(([id, s]) => ({ id, n: (places.get(id) || {}).n, want: s.want, user: (users.get([...places.all()].find((p) => p.id === id)?.acct) || {}).user })),
      logos: [...brand.entries()].filter(([, b]) => b.logo && !b.ok).map(([id, b]) => ({ id, n: (places.get(id) || {}).n, mime: b.mime, img: `data:${b.mime};base64,${b.logo}` })),
      ativos: [...subs.entries()].filter(([, s]) => s.until).map(([id, s]) => ({ id, n: (places.get(id) || {}).n, plan: s.plan, until: s.until })),
    };
  }

  function tick() { const t = now(); for (const [k, v] of sess) if (v.exp < t) { sess.delete(k); dirty = true; } for (const [k, v] of fails) if (v.until && v.until < t) fails.delete(k); save(); }

  return { radiusOf, tierOf, visible, setRad, register, login, userOf, logout, claimPlace, addPlace, approveClaim, rejectClaim, edit, canEdit, placeIds, sub, planOf, choosePlan, markPaid, setBrand, approveLogo, brandOf, logo, addStaff, staff, removeStaff, overview, search, adminView, tick, save, PLANS };
}

module.exports = { createAccounts, PLANS };
