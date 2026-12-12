'use strict';
/*
 * Grupos de amigas/amigos (versão por link): quem vai junto a um ponto de encontro, sem conta e sem foto.
 *  - Quem cria é o criador. Ele escolhe, e pode mudar a qualquer momento:
 *      ap  'approve' (cada pedido de entrada precisa do OK dele) ou 'open' (entra direto, ao abrir o link)
 *      inv 'owner' (só ele passa o link) ou 'members' (qualquer membro passa o link)
 *      closed  fechar o grupo (ninguém novo entra) e reabrir
 *    Ele também remove membros (quem é removido não volta), troca o link (o antigo morre) e encerra o grupo.
 *  - Qualquer um sai quando quiser e não volta mais. Se o criador sai, o grupo passa para o membro mais antigo.
 *  - O convite é um link do WhatsApp com um segredo (#grupo=...). Sem conta: o membro é o apelido da noite do aparelho.
 *  - Quem não é membro não vê ninguém: nem lista, nem contagem, nem foto. Quem abre o link só vê nome, lugar e horário.
 *  - Foto, só entre membros: ANTES DO DIA vale uma foto provisória (a última que a pessoa tinha); a partir do dia do
 *    encontro (12 h antes do horário) a provisória deixa de valer e é apagada: vale a FOTO DO DIA, a que a pessoa tira
 *    na hora ao abrir o app no dia (ao confirmar perfil e interesses), e ela se atualiza sozinha toda vez que ela refaz a foto.
 *  - No radar, quem chegou ao ponto de encontro (dentro do raio, na janela do horário) aparece, só para os outros
 *    membros, na cor do grupo, com o apelido e a foto do dia. Antes de chegar, aparece como qualquer pessoa.
 *  - Tudo só na memória; some 12 h depois do horário marcado.
 */
const crypto = require('crypto');
const { cleanName } = require('./words.js');

const AFTER_MS = 12 * 3600_000;          // o grupo vive até 12 h depois do horário
const BEFORE_MS = 60 * 60_000;           // e aparece no radar a partir de 1 h antes (somando a tolerância)
const MAX_OWNED = 3;
const MAX_MEMBERS = 30;
const MAX_PENDING = 40;
const DAY_MS = 12 * 3600_000;            // o "dia" do encontro começa 12 h antes do horário
const MAX_THUMB = 16_000;
const JPEG = /^data:image\/jpeg;base64,[A-Za-z0-9+/=]+$/;
const COLORS = ['#FF6B6B', '#FFB300', '#00C2A8', '#3CC8FF', '#B388FF', '#FF6BD6', '#7CDB6B', '#FFD166'];

const okLat = (v) => Number.isFinite(v) && v >= -90 && v <= 90;
const okLng = (v) => Number.isFinite(v) && v >= -180 && v <= 180;
const hex = (n) => crypto.randomBytes(n).toString('hex');
const nickOf = (s) => String(s || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, 20);
const pname = (s) => String(s || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, 40);

function createGrupos(opts = {}) {
  const now = opts.now || (() => Date.now());
  const notify = opts.notify || (() => {});
  const friendsApi = opts.friends || null;           // contatos.js: amigos(as) fora de grupo ({ areFriends, friends })
  const isBlocked = opts.blocked || (() => false);   // bloqueados (nos dois sentidos) nunca são "amigos"
  const keyOf = opts.keyOf || ((p) => p);            // apelido da noite -> chave estável do aparelho (convites chegam mesmo com o amigo fora do app)
  const resolve = opts.resolve || ((p, id) => { const m = matesOf(p).find((x) => x.id === id); return m ? { key: m.id, nick: m.nick } : null; });   // id (apelido de hoje ou id da lista de amigos) -> { key, nick }
  const notifyKey = opts.notifyKey || ((key, o) => notify(key, o));
  const dayThumb = opts.dayThumb || (() => '');      // foto do dia de quem está no radar agora (tirada na hora)
  const groups = new Map();        // id -> grupo
  const byKey = new Map();         // segredo do convite -> id

  const alive = (g) => g && now() <= g.at + AFTER_MS;
  const isMember = (g, p) => g.mem.has(p);
  const may = (g, p) => g.owner === p;                  // só o criador mexe nas regras
  const beforeDay = (g) => now() < g.at - DAY_MS;       // antes do dia: vale a foto provisória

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
      mem: new Map([[p, { nick, at: now(), th: '', dth: '', dat: 0 }]]), pend: new Map(), ban: new Set(), cv: new Map(),
    };
    setKey(g); groups.set(g.id, g);
    const add = Array.isArray(o.add) ? o.add.slice(0, 30) : [];                 // amigos(as) já escolhidos na criação: recebem convite direto
    for (const to of add) invite(p, g.id, to);
    return { code: 200, id: g.id, k: g.k };
  }

  /** Convida um amigo(a) (ou quem já está num grupo comigo) direto, sem link, mesmo que ele(a) esteja fora do app (recebe o aviso no celular). 204; 403; 404; 429. */
  function invite(p, id, to) {
    const g = find(id); if (!g) return 404; if (!isMember(g, p) || !(may(g, p) || g.inv === 'members')) return 403;
    const t = resolve(p, to); if (!t || !t.key) return 403;
    for (const q of g.mem.keys()) if (keyOf(q) === t.key) return 404;
    if (g.cv.has(t.key)) return 404;
    if (g.cv.size >= MAX_PENDING || g.mem.size >= MAX_MEMBERS) return 429;
    g.cv.set(t.key, { nick: t.nick, from: g.mem.get(p).nick, at: now() }); notifyKey(t.key, { k: 'gconv', id: p, g: g.id });
    return 204;
  }
  /** Quem foi convidado direto responde. Entrar não precisa de aprovação (foi o próprio grupo que chamou). 204; 404. */
  function answer(p, id, ok) {
    const g = find(id); const key = keyOf(p); if (!g || !g.cv.has(key) || g.ban.has(p)) return 404;
    const x = g.cv.get(key); g.cv.delete(key); if (!ok) return 204;
    if (g.mem.size >= MAX_MEMBERS) return 429;
    g.mem.set(p, { nick: x.nick, at: now(), th: '', dth: '', dat: 0 }); notify(g.owner, { k: 'gjoin', id: p, g: g.id }); return 204;
  }
  /** Quem está no grupo [id], se [p] é membro: [{ id, nick }]. */
  function membersOf(p, id) { const g = find(id); return g && isMember(g, p) ? [...g.mem].map(([q, m]) => ({ id: q, nick: m.nick })) : []; }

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
      g.mem.set(p, { nick: nk, at: now(), th: '', dth: '', dat: 0 }); notify(g.owner, { k: 'gjoin', id: p, g: g.id });
      return { code: 200, st: 'in', id: g.id };
    }
    if (g.pend.size >= MAX_PENDING) return { code: 429 };
    g.pend.set(p, { nick: nk, at: now() }); notify(g.owner, { k: 'gpend', id: p, g: g.id });
    return { code: 200, st: 'pending', id: g.id };
  }

  const admit = (g, p) => { const x = g.pend.get(p); g.pend.delete(p); g.mem.set(p, { nick: x.nick, at: now(), th: '', dth: '', dat: 0 }); notify(p, { k: 'gin', id: g.owner, g: g.id }); };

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

  /**
   * Sai do grupo quando quiser, e NÃO volta (nem pelo mesmo link). Se quem sai é o criador, o grupo passa para quem
   * entrou há mais tempo; se não sobra ninguém, o grupo acaba.
   */
  function leave(p, id) {
    const g = find(id); if (!g) return 404;
    if (!g.mem.has(p) && !g.pend.has(p)) return 404;
    g.pend.delete(p); g.mem.delete(p); g.ban.add(p);
    if (g.owner === p) {
      const next = [...g.mem].sort((a, b) => a[1].at - b[1].at)[0];
      if (!next) { byKey.delete(g.k); groups.delete(g.id); return 204; }
      g.owner = next[0]; notify(next[0], { k: 'gown', id: p, g: g.id });
    }
    return 204;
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

  /** A foto que vale de [q] no grupo [g]: a do dia (radar, tirada na hora) ou, antes do dia, a provisória. */
  function shown(g, q) {
    const d = dayThumb(q); if (d) return { th: d, ph: 2 };                // no radar agora: a foto que acabou de tirar
    const m = g.mem.get(q);
    if (m && m.dth && now() - m.dat < 24 * 3600_000) return { th: m.dth, ph: 2 };   // abriu o app hoje (confirmou perfil e interesses)
    if (m && m.th && beforeDay(g)) return { th: m.th, ph: 1 };
    return { th: '', ph: 0 };
  }
  /**
   * Foto de um membro. Antes do dia vale como PROVISÓRIA. No dia (12 h antes do horário em diante) vale como FOTO DO DIA e
   * passa na frente de tudo: o app a manda sempre que a pessoa abre o app no dia, tira a foto e confirma perfil e
   * interesses, então ela se atualiza sozinha. 204; 400 foto ruim; 403 não é membro.
   */
  function photo(p, id, th) {
    const g = find(id); if (!g) return 404; const m = g.mem.get(p); if (!m) return 403;
    const t = String(th || ''); if (!JPEG.test(t) || t.length > MAX_THUMB) return 400;
    if (beforeDay(g)) m.th = t; else { m.dth = t; m.dat = now(); }
    return 204;
  }
  /** Fotos dos membros, só para membros: { idDoMembro: foto }. null se não for membro. */
  function pics(p, id) {
    const g = find(id); if (!g || !isMember(g, p)) return null;
    const o = {}; for (const q of g.mem.keys()) { const x = shown(g, q); if (x.th) o[q] = x.th; }
    return o;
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
      if (g.cv.has(keyOf(p))) { out.push({ id: g.id, n: g.n, pn: g.pn, at: g.at, st: 'invited', from: g.cv.get(keyOf(p)).from }); continue; }
      if (!isMember(g, p)) continue;
      const own = g.owner === p;
      const o = {
        id: g.id, n: g.n, pn: g.pn, lat: g.lat, lng: g.lng, r: g.r, at: g.at, w: g.w, color: g.color, st: 'in', own: own ? 1 : 0,
        ap: g.ap, inv: g.inv, closed: g.closed, mem: [...g.mem].map(([q, m]) => ({ id: q, nick: m.nick, own: q === g.owner ? 1 : 0, ph: shown(g, q).ph })),   // ph: 0 sem foto, 1 provisória, 2 foto do dia
      };
      if (own || g.inv === 'members') o.k = g.k;
      if (own) { o.pend = [...g.pend].map(([q, m]) => ({ id: q, nick: m.nick })); }
      if (isMember(g, p)) o.cv = [...g.cv.values()].map((x) => x.nick);
      out.push(o);
    }
    return out;
  }

  /** [a] e [b] estão juntos em algum grupo (são amigos): é o que permite apresentar um ao outro. */
  function mates(a, b) {
    if (isBlocked(a, b)) return false;
    if (friendsApi && friendsApi.areFriends(a, b)) return true;
    for (const g of groups.values()) if (alive(g) && g.mem.has(a) && g.mem.has(b)) return true;
    return false;
  }
  /** Amigos de [p] (quem está em algum grupo com ele): [{ id, nick }]. */
  function matesOf(p) {
    const m = new Map();
    for (const g of groups.values()) if (alive(g) && g.mem.has(p)) for (const [q, x] of g.mem) if (q !== p && !m.has(q)) m.set(q, x.nick);
    if (friendsApi) for (const f of friendsApi.friends(p)) if (!m.has(f.id)) m.set(f.id, f.nick);
    return [...m].filter(([id]) => !isBlocked(p, id)).map(([id, nick]) => ({ id, nick }));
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

  function tick() {
    for (const [id, g] of groups) {
      if (!alive(g)) { byKey.delete(g.k); groups.delete(id); continue; }
      if (!beforeDay(g)) for (const m of g.mem.values()) m.th = '';        // chegou o dia: apaga as provisórias
    }
  }

  return { create, invite, answer, membersOf, peek, join, decide, kick, leave, set, rotate, end, mine, of, photo, pics, mates, matesOf, tick, MAX_MEMBERS };
}

module.exports = { createGrupos };
