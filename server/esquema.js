'use strict';
/*
 * Esquema da versão por link: interesse em SEGREDO, decidido aqui no servidor.
 *  - Marcar interesse em alguém não avisa essa pessoa. Ninguém consegue ler os interesses de ninguém (nem um app
 *    modificado), porque eles nunca saem daqui.
 *  - Quando os dois lados marcaram um ao outro, "deu esquema": todos são avisados na hora e passam a se ver com a
 *    posição precisa (só entre eles). Se um desiste ou bloqueia, acaba, e volta o ponto aproximado.
 *  - Casal: o interesse do casal só vale quando OS DOIS marcaram (cada um no próprio celular). Quando um marca, o par
 *    recebe "seu par curtiu" para ver e decidir também.
 *  - Tudo só na memória e com prazo de uma noite (12 h). Nada vai para o disco.
 * Os ids aqui são de "entidade": uma pessoa (o apelido da noite) ou um casal (o apelido de um dos dois). [groups] diz
 * quem é quem: entityId(apelido) e members(entidade).
 */

const TTL_MS = 12 * 3600_000;
const MAX_LIKES = 40;            // interesses por noite (contra quem marca todo mundo)
const ACTS = new Set(['going', 'come', 'here', 'bye']);

function createEsquema(opts = {}) {
  const now = opts.now || (() => Date.now());
  const notify = opts.notify || (() => {});
  const groups = opts.groups || { entityId: (p) => p, members: (e) => [e] };
  const likes = new Map();       // apelido -> Map(entidade -> quando)
  const matches = new Map();     // "a|b" (entidades, ordenado) -> { at }
  const blocks = new Map();      // apelido -> Map(entidade -> quando)  (vale 24 h; o apelido da noite muda todo dia)
  const count = new Map();       // apelido -> { n, at } interesses na noite

  const key = (a, b) => (a < b ? a + '|' + b : b + '|' + a);
  const fresh = (at) => now() - at < TTL_MS;
  const ent = (p) => groups.entityId(p);
  const mem = (e) => groups.members(e);
  const tell = (list, o, except) => { for (const m of list) if (m !== except) notify(m, o); };

  function liked(p, e) { const at = likes.get(p)?.get(e); return !!(at && fresh(at)); }
  /** A entidade [a] (todos os seus membros) marcou [b]. */
  function wants(a, b) { const m = mem(a); return m.length > 0 && m.every((p) => liked(p, b)); }
  function matched(a, b) { const m = matches.get(key(a, b)); return !!(m && fresh(m.at)); }
  function blockedBy(p, e) { const at = blocks.get(p)?.get(e); return !!(at && now() - at < 2 * TTL_MS); }
  function blocked(a, b) { return mem(a).some((p) => blockedBy(p, b)) || mem(b).some((p) => blockedBy(p, a)); }

  /** Marca interesse. 200 {match, par}; 400 não dá (saiu ou não combina); 409 bloqueado; 429 passou do limite. */
  function like(p, q, ok = true) {
    const e = ent(p);
    if (!e || e === q || !ok) return { code: 400 };
    if (blocked(e, q)) return { code: 409 };
    let c = count.get(p); if (!c || !fresh(c.at)) { c = { n: 0, at: now() }; count.set(p, c); }
    let m = likes.get(p); if (!m) { m = new Map(); likes.set(p, m); }
    if (!m.has(q)) { if (c.n >= MAX_LIKES) return { code: 429 }; c.n++; }
    m.set(q, now());
    if (matched(e, q)) return { code: 200, match: true, par: true };
    const par = wants(e, q);
    if (!par) tell(mem(e), { k: 'par', id: q }, p);                       // casal: falta o par; ele fica sabendo
    if (par && wants(q, e)) {
      matches.set(key(e, q), { at: now() });
      tell(mem(q), { k: 'esq', id: e }); tell(mem(e), { k: 'esq', id: q });
      return { code: 200, match: true, par: true };
    }
    return { code: 200, match: false, par };
  }

  /** Tira o interesse (e desfaz o esquema, se havia). */
  function unlike(p, q) { likes.get(p)?.delete(q); const e = ent(p); if (e) end(e, q, p); }
  function end(e, q, by) {
    if (!matches.delete(key(e, q))) return;
    tell(mem(q), { k: 'fim', id: e }); tell(mem(e), { k: 'fim', id: q }, by);
  }

  /** Recado entre quem deu esquema: "estou indo", "vem você", "cheguei", "desisti". O par (no casal) também fica sabendo. */
  function act(p, q, a) {
    if (!ACTS.has(a)) return 400;
    const e = ent(p);
    if (!e || !matched(e, q)) return 403;
    if (a === 'bye') { for (const x of mem(e)) likes.get(x)?.delete(q); end(e, q, p); return 204; }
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
    if (matches.delete(key(e, q))) tell(mem(q), { k: 'fim', id: e });
    return 204;
  }

  /** O que eu tenho agora: quem eu marquei, quem meu par marcou (casal) e com quem deu esquema. */
  function mine(p) {
    const e = ent(p) || p;
    const l = []; for (const [q, at] of likes.get(p) || []) if (fresh(at)) l.push(q);
    const par = []; for (const x of mem(e)) if (x !== p) for (const [q, at] of likes.get(x) || []) if (fresh(at) && !par.includes(q)) par.push(q);
    const m = []; for (const [k, v] of matches) if (fresh(v.at)) { const [a, b] = k.split('|'); if (a === e) m.push(b); else if (b === e) m.push(a); }
    return { likes: l, par, matches: m };
  }

  function tick() {
    for (const [p, m] of likes) { for (const [q, at] of m) if (!fresh(at)) m.delete(q); if (!m.size) likes.delete(p); }
    for (const [k, v] of matches) if (!fresh(v.at)) matches.delete(k);
    for (const [p, c] of count) if (!fresh(c.at)) count.delete(p);
    for (const [p, m] of blocks) { for (const [q, at] of m) if (now() - at >= 2 * TTL_MS) m.delete(q); if (!m.size) blocks.delete(p); }
  }

  return { like, unlike, act, block, mine, matched, blocked, tick };
}

module.exports = { createEsquema, MAX_LIKES };
