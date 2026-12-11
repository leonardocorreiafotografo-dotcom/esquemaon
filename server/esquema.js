'use strict';
/*
 * Esquema da versão por link: interesse em SEGREDO, decidido aqui no servidor.
 *  - Marcar interesse em alguém não avisa essa pessoa. Ninguém consegue ler os interesses de ninguém (nem um app
 *    modificado), porque eles nunca saem daqui.
 *  - Quando os dois marcaram um ao outro, "deu esquema": os dois são avisados na hora e passam a se ver com a
 *    posição precisa (só entre os dois). Se um desiste ou bloqueia, acaba, e volta o ponto aproximado.
 *  - Tudo só na memória e com prazo de uma noite (12 h). Nada vai para o disco.
 */

const TTL_MS = 12 * 3600_000;
const MAX_LIKES = 40;            // interesses por noite (contra quem marca todo mundo)
const ACTS = new Set(['going', 'come', 'here', 'bye']);

function createEsquema(opts = {}) {
  const now = opts.now || (() => Date.now());
  const notify = opts.notify || (() => {});
  const likes = new Map();       // eu -> Map(pessoa -> quando)
  const matches = new Map();     // "a|b" (ordenado) -> { at }
  const blocks = new Map();      // eu -> Map(pessoa -> quando)  (vale 24 h; o apelido da noite muda todo dia)
  const count = new Map();       // eu -> { n, at } interesses na noite

  const key = (a, b) => (a < b ? a + '|' + b : b + '|' + a);
  const fresh = (at) => now() - at < TTL_MS;

  function blocked(a, b) { const x = blocks.get(a)?.get(b), y = blocks.get(b)?.get(a); return !!((x && now() - x < 2 * TTL_MS) || (y && now() - y < 2 * TTL_MS)); }
  function matched(a, b) { const m = matches.get(key(a, b)); return !!(m && fresh(m.at)); }
  function liked(a, b) { const at = likes.get(a)?.get(b); return !!(at && fresh(at)); }

  /** Marca interesse. 200 {match:true|false}; 409 já bloqueado; 429 passou do limite da noite. */
  function like(p, q, ok = true) {
    if (p === q || !ok) return { code: 400 };
    if (blocked(p, q)) return { code: 409 };
    let c = count.get(p); if (!c || !fresh(c.at)) { c = { n: 0, at: now() }; count.set(p, c); }
    let m = likes.get(p); if (!m) { m = new Map(); likes.set(p, m); }
    if (!m.has(q)) { if (c.n >= MAX_LIKES) return { code: 429 }; c.n++; }
    m.set(q, now());
    if (liked(q, p) && !matched(p, q)) {
      matches.set(key(p, q), { at: now() });
      notify(q, { k: 'esq', id: p }); notify(p, { k: 'esq', id: q });
      return { code: 200, match: true };
    }
    return { code: 200, match: matched(p, q) };
  }

  /** Tira o interesse (e desfaz o esquema, se havia). */
  function unlike(p, q) {
    likes.get(p)?.delete(q);
    end(p, q);
  }
  function end(p, q) { if (matches.delete(key(p, q))) notify(q, { k: 'fim', id: p }); }

  /** Recado entre quem deu esquema: "estou indo", "vem você", "cheguei", "desisti". */
  function act(p, q, a) {
    if (!ACTS.has(a)) return 400;
    if (!matched(p, q)) return 403;
    if (a === 'bye') { likes.get(p)?.delete(q); end(p, q); return 204; }
    notify(q, { k: 'act', id: p, a });
    return 204;
  }

  function block(p, q) {
    if (p === q) return 400;
    let s = blocks.get(p); if (!s) { s = new Map(); blocks.set(p, s); }
    s.set(q, now());
    likes.get(p)?.delete(q); likes.get(q)?.delete(p);
    if (matches.delete(key(p, q))) notify(q, { k: 'fim', id: p });
    return 204;
  }

  /** O que eu tenho agora: em quem marquei interesse e com quem deu esquema (para reabrir a página). */
  function mine(p) {
    const l = []; for (const [q, at] of likes.get(p) || []) if (fresh(at)) l.push(q);
    const m = []; for (const [k, v] of matches) if (fresh(v.at)) { const [a, b] = k.split('|'); if (a === p) m.push(b); else if (b === p) m.push(a); }
    return { likes: l, matches: m };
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
