'use strict';
/*
 * Grupos de amigas/amigos (versão por link): quem vai junto a um ponto de encontro, sem conta e sem foto.
 *  - Quem cria é o criador. Ele escolhe, e pode mudar a qualquer momento:
 *      ap  'approve' (cada pedido de entrada precisa do OK dele) ou 'open' (entra direto, ao abrir o link)
 *      inv 'owner' (só ele passa o link) ou 'members' (qualquer membro passa o link)
 *      closed  fechar o grupo (ninguém novo entra) e reabrir
 *    Ele também remove membros (quem é removido não volta), troca o link (o antigo morre) e encerra o grupo.
 *  - O convite é um link do WhatsApp com um segredo (#grupo=...). Sem conta: o membro é o apelido da noite do aparelho.
 *  - Quem não é membro não vê ninguém: nem lista, nem contagem. Quem abre o link só vê nome, lugar e horário.
 *  - No radar, quem chegou ao ponto de encontro (dentro do raio, na janela do horário) aparece, só para os outros
 *    membros, como ponto da cor do grupo com o apelido. Nunca foto. Antes de chegar, aparece como qualquer pessoa.
 *  - Tudo só na memória; some 12 h depois do horário marcado.
 */
const crypto = require('crypto');
const { cleanName } = require('./words.js');

const AFTER_MS = 12 * 3600_000;          // o grupo vive até 12 h depois do horário
const BEFORE_MS = 60 * 60_000;           // e aparece no radar a partir de 1 h antes (somando a tolerância)
const MAX_OWNED = 3;
const MAX_MEMBERS = 30;
const MAX_PENDING = 40;
const COLORS = ['#FF6B6B', '#FFB300', '#00C2A8', '#3CC8FF', '#B388FF', '#FF6BD6', '#7CDB6B', '#FFD166'];

const okLat = (v) => Number.isFinite(v) && v >= -90 && v <= 90;
const okLng = (v) => Number.isFinite(v) && v >= -180 && v <= 180;
const hex = (n) => crypto.randomBytes(n).toString('hex');
const nickOf = (s) => String(s || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, 20);
const pname = (s) => String(s || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, 40);

function createGrupos(opts = {}) {
  const now = opts.now || (() => Date.now());
  const notify = opts.notify || (() => {});
  const groups = new Map();        // id -> grupo
  const byKey = new Map();         // segredo do convite -> id

  const alive = (g) => g && now() <= g.at + AFTER_MS;
  const isMember = (g, p) => g.mem.has(p);
  const may = (g, p) => g.owner === p;                  // só o criador mexe nas regras

  function find(id) { const g = groups.get(id); return alive(g) ? g : null; }
  function setKey(g) { if (g.k) byKey.delete(g.k); g.k = hex(12); byKey.set(g.k, g.id); }

  /**
   * Cria. o = { n (nome), pn (nome do lugar), lat, lng, r (raio de chegada, m), at (ms do horário), w (tolerância, min),
   * ap, inv, nick }. 200 {id, k}; 400 dados ruins; 429 grupos demais.
   */
  function create(p, o = {}) {
    const nm = cleanName(o.n, 4); if (!nm.ok) return { code: 400, why: nm.why };
    const lat = Number(o.lat), lng = Number(o.lng); if (!okLat(lat) || !okLng(lng)) return { code: 400 };
    const at = Number(o.at); if (!Number.isFinite(at) || at < now() - 2 * 3600_000 || at > now() + 14 * 86400_000) return { code: 400 };
    const wn = Number(o.w); const w = wn >= 15 && wn <= 180 ? Math.round(wn) : 60;
    const rn = Number(o.r); const r = rn >= 25 && rn <= 200 ? Math.round(rn) : 60;
    let owned = 0; for (const g of groups.values()) if (alive(g) && g.owner === p) owned++;
    if (owned >= MAX_OWNED) return { code: 429 };
    const nick = nickOf(o.nick) || p.slice(0, 3);
    const g = {
      id: hex(6), k: '', n: nm.name, pn: pname(o.pn), lat, lng, r, at, w, owner: p, color: COLORS[groups.size % COLORS.length],
      ap: o.ap === 'open' ? 'open' : 'approve', inv: o.inv === 'members' ? 'members' : 'owner', closed: false,
      mem: new Map([[p, { nick, at: now() }]]), pend: new Map(), ban: new Set(),
    };
    setKey(g); groups.set(g.id, g);
    return { code: 200, id: g.id, k: g.k };
  }

  /** O que quem abre o link vê antes de entrar: nome, lugar, horário e como entra. Nada de gente. */
  function peek(k) {
    const g = find(byKey.get(String(k || ''))); if (!g) return null;
    return { n: g.n, pn: g.pn, at: g.at, w: g.w, ap: g.ap, closed: g.closed };
  }

  /** Entra (ou pede para entrar) pelo link. 200 {st:'in'|'pending', id}; 404 link inválido; 403 removido; 423 fechado; 429 cheio. */
  function join(p, nick, k) {
    const g = find(byKey.get(String(k || ''))); if (!g) return { code: 404 };
    if (g.ban.has(p)) return { code: 403 };
    if (isMember(g, p)) return { code: 200, st: 'in', id: g.id };
    if (g.pend.has(p)) return { code: 200, st: 'pending', id: g.id };
    if (g.closed) return { code: 423 };
    const nk = nickOf(nick) || p.slice(0, 3);
    if (g.ap === 'open') {
      if (g.mem.size >= MAX_MEMBERS) return { code: 429 };
      g.mem.set(p, { nick: nk, at: now() }); notify(g.owner, { k: 'gjoin', id: p, g: g.id });
      return { code: 200, st: 'in', id: g.id };
    }
    if (g.pend.size >= MAX_PENDING) return { code: 429 };
    g.pend.set(p, { nick: nk, at: now() }); notify(g.owner, { k: 'gpend', id: p, g: g.id });
    return { code: 200, st: 'pending', id: g.id };
  }

  const admit = (g, p) => { const x = g.pend.get(p); g.pend.delete(p); g.mem.set(p, { nick: x.nick, at: now() }); notify(p, { k: 'gin', id: g.owner, g: g.id }); };

  /** Criador aceita ou recusa um pedido. Recusar também impede de pedir de novo. 204; 403 não é o criador; 404; 429 cheio. */
  function decide(p, id, to, ok) {
    const g = find(id); if (!g) return 404; if (!may(g, p)) return 403;
    if (!g.pend.has(to)) return 404;
    if (!ok) { g.pend.delete(to); g.ban.add(to); return 204; }
    if (g.mem.size >= MAX_MEMBERS) return 429;
    admit(g, to); return 204;
  }

  /** Criador remove um membro: ele sai e não volta (nem pelo mesmo link). */
  function kick(p, id, to) {
    const g = find(id); if (!g) return 404; if (!may(g, p)) return 403;
    if (to === g.owner || !g.mem.has(to)) return 404;
    g.mem.delete(to); g.ban.add(to); notify(to, { k: 'gout', id: g.owner, g: g.id });
    return 204;
  }

  /** Sai do grupo (o criador não sai: encerra). */
  function leave(p, id) {
    const g = find(id); if (!g) return 404;
    if (g.owner === p) return 403;
    g.pend.delete(p); return g.mem.delete(p) ? 204 : 404;
  }

  /**
   * Criador muda as regras quando quiser: { ap, inv, closed }.
   *  - inv passa a 'owner': o link antigo morre (quem já o tinha não convida mais).
   *  - ap passa a 'open': quem estava esperando entra.
   */
  function set(p, id, o = {}) {
    const g = find(id); if (!g) return 404; if (!may(g, p)) return 403;
    if (o.inv === 'owner' || o.inv === 'members') { if (o.inv === 'owner' && g.inv !== 'owner') setKey(g); g.inv = o.inv; }
    if (o.closed === true || o.closed === false) g.closed = o.closed;
    if (o.ap === 'open' || o.ap === 'approve') {
      g.ap = o.ap;
      if (o.ap === 'open') for (const q of [...g.pend.keys()]) { if (g.mem.size >= MAX_MEMBERS) break; admit(g, q); }
    }
    return 204;
  }

  /** Troca o link: o antigo deixa de valer. Devolve o novo ou o código de erro. */
  function rotate(p, id) {
    const g = find(id); if (!g) return { code: 404 }; if (!may(g, p)) return { code: 403 };
    setKey(g); return { code: 200, k: g.k };
  }

  /** Encerra o grupo para todos. */
  function end(p, id) {
    const g = find(id); if (!g) return 404; if (!may(g, p)) return 403;
    for (const q of g.mem.keys()) if (q !== p) notify(q, { k: 'gout', id: p, g: g.id });
    byKey.delete(g.k); groups.delete(g.id); return 204;
  }

  /**
   * Meus grupos. Membro vê nome, lugar, horário, a lista (só apelidos) e, se puder convidar, o link.
   * O criador vê também os pedidos. Quem espera aprovação vê só que está esperando.
   */
  function mine(p) {
    const out = [];
    for (const g of groups.values()) {
      if (!alive(g)) continue;
      if (g.pend.has(p)) { out.push({ id: g.id, n: g.n, pn: g.pn, at: g.at, st: 'pending' }); continue; }
      if (!isMember(g, p)) continue;
      const own = g.owner === p;
      const o = {
        id: g.id, n: g.n, pn: g.pn, lat: g.lat, lng: g.lng, r: g.r, at: g.at, w: g.w, color: g.color, st: 'in', own: own ? 1 : 0,
        ap: g.ap, inv: g.inv, closed: g.closed, mem: [...g.mem].map(([q, m]) => ({ id: q, nick: m.nick, own: q === g.owner ? 1 : 0 })),
      };
      if (own || g.inv === 'members') o.k = g.k;
      if (own) o.pend = [...g.pend].map(([q, m]) => ({ id: q, nick: m.nick }));
      out.push(o);
    }
    return out;
  }

  /** Para o radar: grupos de [p] no horário, com quem são os membros. */
  function of(p) {
    const t = now(); const out = [];
    for (const g of groups.values()) {
      if (!alive(g) || !isMember(g, p)) continue;
      if (t < g.at - g.w * 60_000 - BEFORE_MS) continue;
      out.push({ id: g.id, n: g.n, color: g.color, from: g.at - g.w * 60_000 - BEFORE_MS, to: g.at + AFTER_MS, lat: g.lat, lng: g.lng, r: g.r, members: [...g.mem].map(([q, m]) => [q, m.nick]) });
    }
    return out;
  }

  function tick() { for (const [id, g] of groups) if (!alive(g)) { byKey.delete(g.k); groups.delete(id); } }

  return { create, peek, join, decide, kick, leave, set, rotate, end, mine, of, tick, MAX_MEMBERS };
}

module.exports = { createGrupos };
