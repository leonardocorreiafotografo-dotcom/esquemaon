'use strict';
/*
 * Apresentar um amigo(a) a alguém ("fazer esquema" para outra pessoa). Serve a quem entrou como Esquematizar e a
 * qualquer pessoa do app.
 *  - A (quem apresenta) escolhe o AMIGO B (alguém do mesmo grupo, no radar agora) e aponta alguém (T) que combina com B.
 *    Escreve uma frase ("Minha amiga quer ficar com você").
 *  - Nada vai para T antes de B autorizar. B recebe o pedido (com a foto pequena de T e a frase) e decide.
 *  - B autoriza: vira um interesse de B em T, com a marca "apresentado por A" e a frase. T responde como em qualquer
 *    esquema ("Também quero" ou "Agora não"); se T quiser, vale a regra de sempre (esquema entre B e T, e a aproximação
 *    só liga com o sim dela). T só recebe se também combina com B (o perfil dele aceita esse tipo de esquema).
 *  - B recusa ou deixa passar: silêncio. A não sabe se foi recusa ou prazo vencido.
 *  - T pode recusar B e dizer que quer esquema com A (quem o apontou), se A também estiver disponível (ver swap).
 *  - Tudo só na memória; o pedido vale 10 minutos.
 */
const crypto = require('crypto');

const TTL_MS = 10 * 60_000;
const MAX_OUT = 6;               // pedidos de cada pessoa que apresenta, por noite (12 h)
const MAX_IN = 3;                // pedidos esperando cada amigo
const PHRASE_MIN = 3, PHRASE_MAX = 100;
const PSEUDO = /^[0-9a-f]{8}$/;

function clean(t) {
  // sem caracteres de controle, de direção nem invisíveis; espaços juntados; até 100 caracteres
  const bad = /[\u0000-\u001f\u007f-\u009f\u200b-\u200f\u2028-\u202e\u2066-\u2069\ufeff<>]/g;
  const s = String(t == null ? '' : t).replace(bad, ' ').replace(/\s+/g, ' ').trim();
  return Array.from(s).slice(0, PHRASE_MAX).join('').trim();
}

/** deps: { now, notify, esquema, radar, grupos, rude? } */
function createApresenta(d = {}) {
  const now = d.now || (() => Date.now());
  const notify = d.notify || (() => {});
  const { esquema, radar, grupos } = d;
  const reqs = new Map();          // id -> { id, a, b, to, t, nick, th, at, until, st }
  const sent = new Map();          // a -> { n, at }

  const live = (r) => r.st === 'wait' && r.until > now();

  /** 200 {id, s}; 400 dados ruins; 403 não são amigos / amigo fora do radar; 404 a pessoa saiu; 409 já pedido; 429 limite. */
  function create(a, o = {}) {
    const b = String(o.for || ''), to = String(o.to || '');
    if (!PSEUDO.test(b) || !PSEUDO.test(to) || a === b || a === to || b === to) return { code: 400 };
    const t = clean(o.t); if (Array.from(t).length < PHRASE_MIN || (d.rude && d.rude(t))) return { code: 400, why: 'frase' };
    if (!grupos.mates(a, b)) return { code: 403 };                          // só amigos (mesmo grupo)
    if (!radar.introOk(b)) return { code: 403, why: 'amigo' };               // o amigo precisa estar no radar agora
    if (!radar.sees(b, to)) return { code: 404 };                            // a pessoa precisa combinar com o amigo e estar perto
    const eb = radar.entityId(b); if (!eb || esquema.blocked(eb, to) || esquema.hidden(eb, to) || esquema.matched(eb, to)) return { code: 404 };
    for (const r of reqs.values()) if (live(r) && r.a === a && r.b === b && r.to === to) return { code: 409 };
    let c = sent.get(a); if (!c || now() - c.at > 12 * 3600_000) { c = { n: 0, at: now() }; sent.set(a, c); }
    if (c.n >= MAX_OUT) return { code: 429 };
    let wait = 0; for (const r of reqs.values()) if (live(r) && r.b === b) wait++;
    if (wait >= MAX_IN) return { code: 429, why: 'amigo' };
    c.n++;
    const r = { id: crypto.randomBytes(6).toString('hex'), a, b, to, t, nick: radar.nickOf(a) || a.slice(0, 3), th: radar.thumbsOf(to), at: now(), until: now() + TTL_MS, st: 'wait' };
    reqs.set(r.id, r);
    notify(b, { k: 'apr', id: a, r: r.id });
    return { code: 200, id: r.id, s: Math.round(TTL_MS / 1000) };
  }

  const left = (r) => Math.max(0, Math.round((r.until - now()) / 1000));

  /** Meus pedidos: os que o amigo (eu) precisa decidir (inc) e os que eu fiz (out). A foto de T é pequena: sem nome nem dados. */
  function mine(p) {
    const inc = [], out = [];
    for (const r of reqs.values()) {
      if (r.until <= now() && r.st === 'wait') continue;
      if (r.b === p && live(r)) inc.push({ r: r.id, nick: r.nick, t: r.t, to: r.to, th: r.th, s: left(r) });
      if (r.a === p && (live(r) || r.st === 'ok')) out.push({ r: r.id, to: r.to, st: r.st, s: left(r) });
    }
    return { inc, out };
  }

  /**
   * O amigo decide. Autorizar: o interesse sai agora para T (marcado "apresentado por"). 200 {…resultado do like};
   * 204 recusado (silêncio); 404 pedido inexistente; 403 não é para mim; 400 T saiu; 423 já estou ocupado com outro esquema.
   */
  function decide(p, id, ok) {
    const r = reqs.get(id); if (!r) return { code: 404 };
    if (r.b !== p) return { code: 403 };
    if (!live(r)) return { code: 404 };
    if (!ok) { r.st = 'no'; return { code: 204 }; }
    const res = esquema.like(p, r.to, radar.sees(p, r.to), 10, { n: r.nick, t: r.t, a: r.a });
    if (res.code === 423) return { code: 423, busy: res.busy, id: res.id };
    if (res.code !== 200) { r.st = 'no'; return { code: 400 }; }
    r.st = 'ok'; notify(r.a, { k: 'aprok', id: p, r: r.id });
    return { code: 200, match: res.match, par: res.par, s: res.s };
  }

  /**
   * Quem recebeu a apresentação ([t]) pode recusar o amigo ([bId]) e dizer que quer esquema com QUEM O APONTOU. Só vale se
   * quem apontou também está disponível para esquema (pessoa comum no radar, que combina com [t] e está perto): quem entrou
   * como Esquematizar não tem perfil de paquera. O amigo não fica sabendo; para ele, o interesse só acaba no fim do prazo.
   * 200 {match, par, s}; 404 não há apresentação ativa desse amigo; 409 quem apontou não está disponível; 423 ocupado.
   */
  function swap(t, bId) {
    let r = null;
    for (const x of reqs.values()) if (x.st === 'ok' && x.to === t && x.b === bId && !x.sw && now() - x.at < 12 * 3600_000) r = x;
    if (!r || !esquema.mine(t).inc.some((i) => i.id === bId)) return { code: 404 };
    if (!radar.introOk(r.a) || !radar.sees(t, r.a)) return { code: 409 };
    const res = esquema.like(t, r.a, true, 10, { sw: 1 });                  // o interesse de [t] em quem o apontou
    if (res.code === 423) return { code: 423, busy: res.busy, id: res.id };
    if (res.code !== 200) return { code: 409 };
    esquema.hide(t, bId);                                                    // some do amigo em silêncio (sem aviso)
    r.sw = 1; return { code: 200, match: res.match, par: res.par, s: res.s, a: r.a };
  }

  function tick() {
    for (const [id, r] of reqs) if (now() - r.at > 12 * 3600_000) reqs.delete(id);
    for (const [p, c] of sent) if (now() - c.at > 12 * 3600_000) sent.delete(p);
  }
  return { create, mine, decide, swap, tick };
}

module.exports = { createApresenta, clean };
