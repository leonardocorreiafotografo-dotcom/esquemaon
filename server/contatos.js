'use strict';
/*
 * Contatos que duram mais que a noite (o apelido muda todo dia; o aparelho não): amigos(as) e bloqueados.
 *  - O aparelho é identificado só pelo hash do token (nunca o token). Nada de conta, nome ou telefone.
 *  - AMIGOS(AS): um convite por link (#amigo=...) de uso único, que vale 24 h. Quem abre vira amigo(a) do outro, nos dois sentidos,
 *    e pode ser escolhido(a) para fazer esquema, como quem é do mesmo grupo. Qualquer um remove quando quiser.
 *  - BLOQUEADOS: valem para os dois lados, para sempre, até quem bloqueou desbloquear: nenhum vê o outro como pessoa
 *    (sem interesse, sem apresentação, sem grupo). Só quem bloqueou recebe o aviso e vê a pessoa por perto, em cinza.
 *  - Guarda em contatos.json (se houver pasta de dados), só com hashes, apelidos de amizade e a foto pequena de quem foi bloqueado.
 */
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { cleanName } = require('./words.js');

const INVITE_MS = 24 * 3600_000;
const MAX_FRIENDS = 30;
const MAX_INVITES = 5;
const MAX_BLOCKS = 200;
const MAX_THUMB = 16_000;
const JPEG = /^data:image\/jpeg;base64,[A-Za-z0-9+/=]+$/;

function createContatos(opts = {}) {
  const now = opts.now || (() => Date.now());
  const dkOf = opts.dkOf || (() => null);            // apelido da noite -> aparelho (hash)
  const pOf = opts.pOf || (() => null);              // aparelho -> apelido da noite agora (ou null)
  const file = opts.dataDir ? path.join(opts.dataDir, 'contatos.json') : null;
  const fr = new Map();        // dk -> Map(dk2 -> { label, at })
  const bl = new Map();        // dk -> Map(dk2 -> { th, at, nicks:[] })
  const inv = new Map();       // código -> { dk, nick, at }
  const ph = new Map();        // dk -> { th, at }  foto padrão (só para amigos, grupos e convites; vale até a próxima foto)

  if (file) {
    try {
      const d = JSON.parse(fs.readFileSync(file, 'utf8'));
      for (const [a, m] of Object.entries(d.fr || {})) fr.set(a, new Map(Object.entries(m)));
      for (const [a, m] of Object.entries(d.bl || {})) bl.set(a, new Map(Object.entries(m)));
      for (const [a, x] of Object.entries(d.ph || {})) ph.set(a, x);
    } catch (_) { /* primeira vez */ }
  }
  function save() {
    if (!file) return;
    const o = { fr: {}, bl: {}, ph: Object.fromEntries(ph) };
    for (const [a, m] of fr) o.fr[a] = Object.fromEntries(m);
    for (const [a, m] of bl) o.bl[a] = Object.fromEntries(m);
    try { fs.mkdirSync(path.dirname(file), { recursive: true }); fs.writeFileSync(file + '.tmp', JSON.stringify(o), { mode: 0o600 }); fs.renameSync(file + '.tmp', file); } catch (e) { console.error('contatos: não gravei', e.message); }
  }
  // identificador que só o dono da lista entende (não dá para ligar listas de pessoas diferentes)
  const rid = (a, b) => crypto.createHash('sha256').update(a + ':' + b).digest('hex').slice(0, 12);
  const label = (s) => { const r = cleanName(s, 2); return r.ok ? r.name.slice(0, 20) : ''; };
  const dk = (p) => { const d = dkOf(p); return d || null; };

  // ---------------------------------------------------------------- amigos(as)
  function invite(p, nick) {
    const a = dk(p); if (!a) return { code: 400 };
    const n = label(nick); if (n.length < 2) return { code: 400 };
    let live = 0; for (const [k, v] of inv) { if (now() - v.at >= INVITE_MS) inv.delete(k); else if (v.dk === a) live++; }
    if (live >= MAX_INVITES) return { code: 429 };
    if ((fr.get(a) || new Map()).size >= MAX_FRIENDS) return { code: 409 };
    const k = crypto.randomBytes(12).toString('hex'); inv.set(k, { dk: a, nick: n, at: now() });
    return { code: 200, k };
  }
  function peek(k) { const v = inv.get(k); return v && now() - v.at < INVITE_MS ? { nick: v.nick } : null; }
  function join(p, k, nick) {
    const b = dk(p); const v = inv.get(k); if (!b) return { code: 400 };
    if (!v || now() - v.at >= INVITE_MS) return { code: 404 };
    if (v.dk === b) return { code: 400 };
    const n = label(nick); if (n.length < 2) return { code: 400 };
    if (blocked(p, pOf(v.dk)) || (bl.get(v.dk) || new Map()).has(b) || (bl.get(b) || new Map()).has(v.dk)) return { code: 403 };
    const mine = fr.get(b) || new Map(); const theirs = fr.get(v.dk) || new Map();
    if (mine.has(v.dk)) { inv.delete(k); return { code: 409 }; }
    if (mine.size >= MAX_FRIENDS || theirs.size >= MAX_FRIENDS) return { code: 409 };
    mine.set(v.dk, { label: v.nick, at: now() }); theirs.set(b, { label: n, at: now() }); fr.set(b, mine); fr.set(v.dk, theirs);
    inv.delete(k); save();
    return { code: 200, nick: v.nick, other: pOf(v.dk) };
  }
  function remove(p, f) {
    const a = dk(p); if (!a) return 400;
    const m = fr.get(a); if (!m) return 404;
    for (const [b] of m) if (rid(a, b) === f) { m.delete(b); fr.get(b)?.delete(a); save(); return 204; }
    return 404;
  }
  /** Amigos de [p]: [{ f, id, nick, on }] (id = apelido de hoje, se o aparelho dele(a) está ativo). */
  function friends(p) {
    const a = dk(p); const out = [];
    for (const [b, x] of fr.get(a) || []) { const q = pOf(b); out.push({ f: rid(a, b), id: q || rid(a, b).slice(0, 8), nick: x.label, known: !!q, par: x.par ? 1 : 0, parOk: x.par && fr.get(b)?.get(a)?.par ? 1 : 0 }); }
    return out;
  }
  /** O aparelho (hash) de um amigo(a) de [p], pelo identificador da lista (f). */
  function friendDk(p, f) { const a = dk(p); if (!a) return null; for (const [b] of fr.get(a) || []) if (rid(a, b) === f) return b; return null; }
  /** Perfil de casal: marca qual amigo(a) é meu parceiro(a) (só um). f vazio desmarca. 204; 404. */
  function setPartner(p, f) {
    const a = dk(p); const m = a && fr.get(a); if (!m) return f ? 404 : 204;
    let hit = !f; for (const [b, x] of m) { const on = !!f && rid(a, b) === f; if (on) hit = true; if (!!x.par !== on) x.par = on ? 1 : 0; }
    if (!hit) return 404; save(); return 204;
  }
  /** Foto padrão de [p] (pequena, JPEG): aparece só para amigos(as), em grupos e em convites; vale até a próxima. 204; 400. */
  function setPhoto(p, th) {
    const a = dk(p); if (!a || typeof th !== 'string' || th.length > MAX_THUMB || !JPEG.test(th)) return 400;
    const o = ph.get(a); if (o && o.th === th) return 204; ph.set(a, { th, at: now() }); save(); return 204;
  }
  const photoOfDk = (d) => (ph.get(d) || {}).th || '';
  /** Fotos padrão dos amigos(as) de [p]: { f: foto }. */
  function friendPhotos(p) { const a = dk(p); const out = {}; for (const [b] of fr.get(a) || []) { const t = photoOfDk(b); if (t) out[rid(a, b)] = t; } return out; }
  /** Foto padrão de [q] vista por [p]: só se forem amigos ou estiverem num grupo juntos (quem chama confere o grupo). */
  const photoIfFriend = (p, q) => (areFriends(p, q) ? photoOfDk(dk(q)) : '');
  const areFriendKey = (p, d) => { const a = dk(p); return !!(a && d && fr.get(a)?.has(d)); };
  const blockedDk = (a, b) => !!(a && b && (bl.get(a)?.has(b) || bl.get(b)?.has(a)));
  function areFriends(p, q) { const a = dk(p), b = dk(q); return !!(a && b && fr.get(a)?.has(b)); }

  // ---------------------------------------------------------------- bloqueados
  /** [p] bloqueou o aparelho de [q] (guarda a foto pequena para o aviso em cinza). */
  function block(p, q, thumb) {
    const a = dk(p), b = dk(q); if (!a || !b || a === b) return 400;
    let m = bl.get(a); if (!m) { m = new Map(); bl.set(a, m); }
    if (!m.has(b) && m.size >= MAX_BLOCKS) return 429;
    const old = m.get(b); const th = typeof thumb === 'string' && thumb.length <= MAX_THUMB && JPEG.test(thumb) ? thumb : (old && old.th) || '';
    m.set(b, { th, at: old ? old.at : now(), nicks: [...new Set([...(old ? old.nicks : []), q])].slice(-8) });
    fr.get(a)?.delete(b); fr.get(b)?.delete(a);             // bloquear também desfaz a amizade
    save(); return 204;
  }
  /** Os dois lados: um bloqueou o outro (nunca mais se veem, até desbloquear). */
  function blocked(p, q) {
    const a = dk(p), b = dk(q); if (!a || !b) return false;
    return !!(bl.get(a)?.has(b) || bl.get(b)?.has(a));
  }
  /** [p] é quem bloqueou [q] (só ele vê o aviso em cinza). */
  function blockedBy(p, q) { const a = dk(p), b = dk(q); return !!(a && b && bl.get(a)?.has(b)); }
  function blockList(p) {
    const a = dk(p); const out = [];
    for (const [b, x] of bl.get(a) || []) out.push({ b: rid(a, b), th: x.th, at: x.at });
    return out.sort((x, y) => y.at - x.at);
  }
  /** Desbloqueia por identificador da lista (b) ou pelo apelido de hoje (to). Devolve os apelidos que valiam, ou null. */
  function unblock(p, { b, to }) {
    const a = dk(p); const m = bl.get(a); if (!a || !m) return null;
    for (const [d, x] of m) if ((b && rid(a, d) === b) || (to && dk(to) === d)) { m.delete(d); if (!m.size) bl.delete(a); save(); return x.nicks || []; }
    return null;
  }
  return { invite, peek, join, remove, friends, friendDk, setPartner, setPhoto, photoOfDk, friendPhotos, photoIfFriend, areFriendKey, blockedDk, dkOf: dk, areFriends, block, blocked, blockedBy, blockList, unblock, _fr: fr, _bl: bl };
}

module.exports = { createContatos };
