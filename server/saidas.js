'use strict';
/*
 * Convite para sair ("bora sair hoje?"): alguém escolhe um lugar (ou um ponto no mapa) e um horário e chama
 * amigos(as) e/ou um grupo fixo. Cada convidado responde "Aceitar" ou "Hoje não". Também dá para mandar o link
 * (WhatsApp) a quem ainda não está no app: quem abre o link responde do mesmo jeito.
 *  - Só dá para chamar quem já é amigo(a) ou está num grupo com você (e não está bloqueado).
 *  - Quem convida vê quem aceitou (só apelido). Recusar não vira aviso de "não": fica só "ainda sem resposta".
 *  - Tudo só na memória; some 6 h depois do horário combinado.
 */
const crypto = require('crypto');

const AFTER_MS = 6 * 3600_000;
const MAX_OWNED = 5;
const MAX_INV = 30;
const hex = (n) => crypto.randomBytes(n).toString('hex');
const nickOf = (s) => String(s || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, 20);
const pname = (s) => String(s || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, 40);
const okLat = (v) => Number.isFinite(v) && v >= -90 && v <= 90;
const okLng = (v) => Number.isFinite(v) && v >= -180 && v <= 180;

function createSaidas(opts = {}) {
  const now = opts.now || (() => Date.now());
  const notify = opts.notify || (() => {});
  const mates = opts.mates || (() => []);                    // (p) => [{ id, nick }]  amigos e gente de grupo
  const groupMembers = opts.groupMembers || (() => []);      // (p, gid) => [{ id, nick }]
  const isBlocked = opts.blocked || (() => false);
  const all = new Map();                                     // id -> saída
  const byKey = new Map();                                   // segredo do link -> id

  const alive = (s) => s && now() <= s.at + AFTER_MS;
  const find = (id) => { const s = all.get(id); return alive(s) ? s : null; };

  /** o = { pn, lat, lng, at, nick, to: [ids], g: [ids de grupo] }. 200 {id, k, n}; 400; 429. */
  function create(p, o = {}) {
    const lat = Number(o.lat), lng = Number(o.lng); if (!okLat(lat) || !okLng(lng)) return { code: 400 };
    const at = Number(o.at); if (!Number.isFinite(at) || at < now() - 3600_000 || at > now() + 7 * 86400_000) return { code: 400 };
    let owned = 0; for (const s of all.values()) if (alive(s) && s.owner === p) owned++;
    if (owned >= MAX_OWNED) return { code: 429 };
    const ok = new Map(mates(p).map((m) => [m.id, m.nick]));
    const want = new Map();
    for (const id of (Array.isArray(o.to) ? o.to : []).slice(0, MAX_INV)) if (ok.has(id) && id !== p) want.set(id, ok.get(id));
    for (const gid of (Array.isArray(o.g) ? o.g : []).slice(0, 5)) for (const m of groupMembers(p, gid)) if (m.id !== p && !want.has(m.id)) want.set(m.id, m.nick);
    for (const id of [...want.keys()]) if (isBlocked(p, id)) want.delete(id);
    const s = { id: hex(6), k: hex(12), owner: p, nick: nickOf(o.nick) || p.slice(0, 3), pn: pname(o.pn) || 'Ponto no mapa', lat, lng, at, inv: new Map() };
    for (const [id, nick] of [...want].slice(0, MAX_INV)) s.inv.set(id, { nick, st: 'wait' });
    all.set(s.id, s); byKey.set(s.k, s.id);
    for (const id of s.inv.keys()) notify(id, { k: 'sai', id: p, s: s.id });
    return { code: 200, id: s.id, k: s.k, n: s.inv.size };
  }

  /** O que quem abre o link vê: quem chamou, lugar e horário. */
  function peek(k) { const s = find(byKey.get(String(k || ''))); return s ? { nick: s.nick, pn: s.pn, at: s.at } : null; }

  /** Resposta: por id (convidado direto) ou por link k (nick = apelido de quem responde). 204; 404; 429 cheio. */
  function answer(p, { id, k, nick }, yes) {
    const s = find(id ? id : byKey.get(String(k || ''))); if (!s || s.owner === p) return 404;
    if (isBlocked(s.owner, p)) return 404;
    let x = s.inv.get(p);
    if (!x) {
      if (id) return 404;                                              // por id só quem foi chamado
      if (s.inv.size >= MAX_INV) return 429;
      x = { nick: nickOf(nick) || p.slice(0, 3), st: 'wait' }; s.inv.set(p, x);
    }
    x.st = yes ? 'yes' : 'no';
    if (yes) notify(s.owner, { k: 'saia', id: p, s: s.id });
    return 204;
  }

  /** Quem criou cancela. */
  function cancel(p, id) { const s = find(id); if (!s || s.owner !== p) return 404; all.delete(s.id); byKey.delete(s.k); return 204; }

  /** inc: o que me chamaram (com a minha resposta); out: o que eu chamei e quem aceitou. */
  function mine(p) {
    const inc = [], out = [];
    for (const s of all.values()) {
      if (!alive(s)) continue;
      const yes = [...s.inv.values()].filter((x) => x.st === 'yes');
      if (s.owner === p) { out.push({ id: s.id, k: s.k, pn: s.pn, lat: s.lat, lng: s.lng, at: s.at, n: s.inv.size, yes: yes.map((x) => x.nick) }); continue; }
      const x = s.inv.get(p); if (!x || x.st === 'no') continue;
      inc.push({ id: s.id, nick: s.nick, pn: s.pn, lat: s.lat, lng: s.lng, at: s.at, st: x.st, yes: yes.length });
    }
    inc.sort((a, b) => a.at - b.at); out.sort((a, b) => a.at - b.at);
    return { inc, out };
  }

  function tick() { for (const [id, s] of all) if (!alive(s)) { all.delete(id); byKey.delete(s.k); } }
  return { create, peek, answer, cancel, mine, tick };
}

module.exports = { createSaidas };
