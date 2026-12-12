'use strict';
/*
 * Esquema da versão por link, para quem está no MESMO lugar (poucas opções): interesse com prazo, decidido aqui.
 *  - Quem marca interesse escolhe um prazo (5, 10, 15 ou 20 min). A outra pessoa é avisada na hora e vê quem foi.
 *  - Ela responde "também quero" (deu esquema: todos avisados, posição precisa só entre eles) ou "agora não".
 *  - "Agora não" é silencioso: para ela, quem marcou some na hora; para quem marcou, ela continua aparecendo até o
 *    fim do prazo e então some. Se ninguém responde, no fim do prazo os dois somem um para o outro. Quem marcou nunca
 *    sabe se foi recusa ou prazo vencido.
 *  - Ocultar (triagem): qualquer um pode sumir para alguém antes de qualquer interesse; os dois deixam de se ver.
 *  - Casal: o interesse do casal só vale quando OS DOIS marcaram (cada um no próprio celular). Quando um marca, o par
 *    recebe "seu par curtiu" para ver e decidir também.
 *  - Tudo só na memória e com prazo de uma noite (12 h). Nada vai para o disco.
 * Os ids aqui são de "entidade": uma pessoa (o apelido da noite) ou um casal (o apelido de um dos dois). [groups] diz
 * quem é quem: entityId(apelido) e members(entidade).
 */

const TTL_MS = 12 * 3600_000;
const MAX_LIKES = 40;            // interesses por noite (contra quem marca todo mundo)
const ACTS = new Set(['going', 'come', 'here', 'bye']);
const MINS = [5, 10, 15, 20];    // prazos que quem marca pode escolher (minutos)

function createEsquema(opts = {}) {
  const now = opts.now || (() => Date.now());
  const notify = opts.notify || (() => {});
  const groups = opts.groups || { entityId: (p) => p, members: (e) => [e] };
  const likes = new Map();       // apelido -> Map(entidade -> { at, until })
  const ints = new Map();        // "a>b" (entidades) -> { at, until }: o interesse de a em b valendo (todos do casal marcaram)
  const matches = new Map();     // "a|b" (entidades, ordenado) -> { at }
  const hides = new Map();       // entidade -> Map(entidade -> desde quando não vê): recusa, ocultar e "desisti"
  const blocks = new Map();      // apelido -> Map(entidade -> quando)  (vale 24 h; o apelido da noite muda todo dia)
  const count = new Map();       // apelido -> { n, at } interesses na noite

  const key = (a, b) => (a < b ? a + '|' + b : b + '|' + a);
  const fresh = (at) => now() - at < TTL_MS;
  const ent = (p) => groups.entityId(p);
  const mem = (e) => groups.members(e);
  const tell = (list, o, except) => { for (const m of list) if (m !== except) notify(m, o); };
  const left = (until) => Math.max(0, Math.round((until - now()) / 1000));

  function liked(p, e) { const l = likes.get(p)?.get(e); return !!(l && l.until > now() && fresh(l.at)); }
  /** A entidade [a] (todos os seus membros) marcou [b], dentro do prazo. */
  function wants(a, b) { const m = mem(a); return m.length > 0 && m.every((p) => liked(p, b)); }
  function matched(a, b) { const m = matches.get(key(a, b)); return !!(m && fresh(m.at)); }
  function blockedBy(p, e) { const at = blocks.get(p)?.get(e); return !!(at && now() - at < 2 * TTL_MS); }
  function blocked(a, b) { return mem(a).some((p) => blockedBy(p, b)) || mem(b).some((p) => blockedBy(p, a)); }
  /** [a] não vê mais [b]: recusou, ocultou, desistiu, ou um interesse entre os dois venceu sem esquema. */
  function hidden(a, b) {
    if (matched(a, b)) return false;
    const h = hides.get(a)?.get(b); if (h != null && h <= now()) return true;
    for (const k of [a + '>' + b, b + '>' + a]) { const i = ints.get(k); if (i && i.until <= now() && fresh(i.at)) return true; }
    return false;
  }
  function setHide(a, b, from) {
    let m = hides.get(a); if (!m) { m = new Map(); hides.set(a, m); }
    const cur = m.get(b); if (cur == null || from < cur) m.set(b, from);
  }

  /** Marca interesse com prazo [mins]. 200 {match, par, s}; 400 não dá (saiu, não combina, já acabou); 409 bloqueado; 429 limite. */
  function like(p, q, ok = true, mins = 10) {
    const e = ent(p);
    if (!e || e === q || !ok) return { code: 400 };
    if (blocked(e, q)) return { code: 409 };
    if (hidden(e, q)) return { code: 400 };
    if (matched(e, q)) return { code: 200, match: true, par: true };
    const mm = MINS.includes(+mins) ? +mins : 10;
    let c = count.get(p); if (!c || !fresh(c.at)) { c = { n: 0, at: now() }; count.set(p, c); }
    let m = likes.get(p); if (!m) { m = new Map(); likes.set(p, m); }
    if (!liked(p, q)) { if (c.n >= MAX_LIKES) return { code: 429 }; c.n++; m.set(q, { at: now(), until: now() + mm * 60_000 }); }
    const par = wants(e, q);
    if (!par) { tell(mem(e), { k: 'par', id: q }, p); return { code: 200, match: false, par: false }; }   // casal: falta o par
    if (wants(q, e) && !hidden(q, e)) {                                   // a outra parte já tinha marcado: deu esquema
      matches.set(key(e, q), { at: now() }); ints.delete(e + '>' + q); ints.delete(q + '>' + e);
      tell(mem(q), { k: 'esq', id: e }); tell(mem(e), { k: 'esq', id: q });
      return { code: 200, match: true, par: true };
    }
    const k = e + '>' + q;
    if (!ints.has(k) || ints.get(k).until <= now()) {
      const until = Math.min(...mem(e).map((x) => likes.get(x).get(q).until));
      ints.set(k, { at: now(), until });
      if (!hidden(q, e)) tell(mem(q), { k: 'int', id: e, s: left(until) });   // avisa na hora: quem foi e quanto tempo tem
    }
    return { code: 200, match: false, par: true, s: left(ints.get(k).until) };
  }

  /** Quem marcou desiste antes da resposta: vale como prazo vencido agora (os dois somem um para o outro). */
  function unlike(p, q) {
    const e = ent(p); if (!e) return;
    likes.get(p)?.delete(q);
    const i = ints.get(e + '>' + q);
    if (i && i.until > now()) { i.until = now(); tell(mem(q), { k: 'xint', id: e }); }
    end(e, q, p);
  }
  function end(e, q, by) {
    if (!matches.delete(key(e, q))) return;
    tell(mem(q), { k: 'fim', id: e }); tell(mem(e), { k: 'fim', id: q }, by);
  }

  /**
   * "Agora não" ou "ocultar": [p] some para [q] e [q] some para [p]. Se [q] tinha marcado interesse em [p], para [q]
   * nada muda até o fim do prazo dele (assim ele não sabe se foi recusa ou prazo vencido).
   */
  function hide(p, q) {
    const e = ent(p) || p;
    if (e === q || matched(e, q)) return 400;
    setHide(e, q, now());
    const i = ints.get(q + '>' + e);
    setHide(q, e, i && i.until > now() ? i.until : now());
    for (const x of mem(e)) likes.get(x)?.delete(q);
    const mine = ints.get(e + '>' + q); if (mine && mine.until > now()) mine.until = now();
    return 204;
  }

  /** Recado entre quem deu esquema: "estou indo", "vem você", "cheguei", "desisti". O par (no casal) também fica sabendo. */
  function act(p, q, a) {
    if (!ACTS.has(a)) return 400;
    const e = ent(p);
    if (!e || !matched(e, q)) return 403;
    if (a === 'bye') { for (const x of mem(e)) likes.get(x)?.delete(q); end(e, q, p); setHide(e, q, now()); setHide(q, e, now()); return 204; }
    tell(mem(q), { k: 'act', id: e, a });
    tell(mem(e), { k: 'act', id: q, a, par: 1 }, p);
    return 204;
  }

  function block(p, q) {
    const e = ent(p) || p;
    if (e === q) return 400;
    let s = blocks.get(p); if (!s) { s = new Map(); blocks.set(p, s); }
    s.set(q, now());
    for (const x of mem(e)) likes.get(x)?.delete(q);
    for (const x of mem(q)) likes.get(x)?.delete(e);
    ints.delete(e + '>' + q); ints.delete(q + '>' + e);
    if (matches.delete(key(e, q))) tell(mem(q), { k: 'fim', id: e });
    return 204;
  }

  /**
   * O que eu tenho agora: meus interesses com o tempo que falta (likes: [{id, s}]), quem quer me conhecer (inc: [{id, s}]),
   * o que meu par marcou (casal) e com quem deu esquema.
   */
  function mine(p) {
    const e = ent(p) || p;
    const l = []; for (const [q, v] of likes.get(p) || []) if (v.until > now() && fresh(v.at) && !matched(e, q)) l.push({ id: q, s: left(v.until) });
    const par = []; for (const x of mem(e)) if (x !== p) for (const [q] of likes.get(x) || []) if (liked(x, q) && !par.includes(q) && !matched(e, q)) par.push(q);
    const inc = []; for (const [k, v] of ints) { const [a, b] = k.split('>'); if (b === e && v.until > now() && !hidden(e, a) && !matched(e, a)) inc.push({ id: a, s: left(v.until) }); }
    const m = []; for (const [k, v] of matches) if (fresh(v.at)) { const [a, b] = k.split('|'); if (a === e) m.push(b); else if (b === e) m.push(a); }
    return { likes: l, par, inc, matches: m };
  }

  function tick() {
    for (const [p, m] of likes) { for (const [q, v] of m) if (!fresh(v.at)) m.delete(q); if (!m.size) likes.delete(p); }
    for (const [k, v] of ints) if (!fresh(v.at)) ints.delete(k);
    for (const [k, v] of matches) if (!fresh(v.at)) matches.delete(k);
    for (const [p, c] of count) if (!fresh(c.at)) count.delete(p);
    for (const [a, m] of hides) { for (const [b, at] of m) if (now() - at >= TTL_MS) m.delete(b); if (!m.size) hides.delete(a); }
    for (const [p, m] of blocks) { for (const [q, at] of m) if (now() - at >= 2 * TTL_MS) m.delete(q); if (!m.size) blocks.delete(p); }
  }

  return { like, unlike, act, block, hide, mine, matched, blocked, hidden, tick };
}

module.exports = { createEsquema, MAX_LIKES, MINS };
