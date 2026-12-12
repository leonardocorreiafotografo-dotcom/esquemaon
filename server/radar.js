'use strict';
/*
 * Radar local do PWA: quem está ON aparece para quem está a até 100 m, SÓ NA MEMÓRIA (some em 3 minutos sem renovar).
 * Nada vai para o disco. Ninguém recebe a posição exata de ninguém: o servidor devolve um ponto BORRADO (desvio fixo da
 * sessão de até 35 m + um salto novo a cada 5 s dentro de 20 m). Quem não está ON vê só pontos, sem nome nem foto.
 */
const crypto = require('crypto');

const TTL_MS = 3 * 60_000;
// Visibilidade: só enquanto a posição (GPS) continua chegando (TTL_MS) e a pessoa interagiu com o app há menos de BG_VISIBLE_MS.
// Passou disso (tela apagada / inativa) e o GPS ainda manda posição: vira "invisível" (ponto sem nome e sem foto, como o botão
// Invisível). Sem GPS (navegador com a tela apagada) ela segue visível no último lugar por até BG_VISIBLE_MS depois da última posição
// enviada e então some do mapa; segue ativa (esquema,
// interesses e avisos) até BG_LIFE_MS. Voltar ao app (renovar sem bg) normaliza tudo na hora.
const BG_VISIBLE_MS = 30 * 60_000;     // quanto tempo VISÍVEL depois da última interação (tela apagada)
const BG_LIFE_MS = 2 * 3600_000;       // teto de vida em segundo plano (ponto invisível e avisos); depois sai de vez
const VIEW_M = 100;
const HOP_M = 20;
const FIXED_M = 35;
const MAX_ACC_M = 60;
const MAX_THUMB = 16_000;
const STEP_MS = 5_000;
const MAX_PEOPLE = 3000;

const okLat = (v) => Number.isFinite(v) && v >= -90 && v <= 90;
const okLng = (v) => Number.isFinite(v) && v >= -180 && v <= 180;
function meters(aLat, aLng, bLat, bLng) {
  const r = Math.PI / 180;
  const x = (bLat - aLat) * r, y = (bLng - aLng) * r * Math.cos(((aLat + bLat) / 2) * r);
  return Math.sqrt(x * x + y * y) * 6371000;
}
const move = (lat, lng, north, east) => [lat + north / 111320, lng + east / (111320 * Math.cos((lat * Math.PI) / 180))];
const offset = (aLat, aLng, bLat, bLng) => [((bLng - aLng) * 111320 * Math.cos(((aLat + bLat) / 2) * Math.PI / 180)), (bLat - aLat) * 111320];

// Perfil da versão por link ("sinal"). Pessoa: quem sou (w), idade, o que topo, quem quero conhecer (sk; 'c' = aceito
// casal, e aí cr = com quem do casal me relaciono). Casal: cada um entra pelo PRÓPRIO celular com w='c', o próprio gênero
// (g) e com quem se relaciona (rl), e a mesma chave do casal (ck, resumo de um segredo que só os dois têm). O casal só
// existe no radar quando os dois estão ON; aí vira um perfil só, com as duas fotos.
const WHO = new Set(['h', 'm', 'c', 'o', 'e']);      // e = Esquematizar: só apresenta amigos, não aparece para ninguém
const GEN = new Set(['h', 'm', 'o']);
const WANTS = new Set(['cv', 'dc', 'fc', 'sr', 'am', 'cs']);   // conversar, dançar, ficar, algo sério, amizade, conhecer casal
const setOf = (v, ok, n) => [...new Set((Array.isArray(v) ? v : []).map(String).filter((x) => ok.has(x)))].slice(0, n);
function profile(o) {
  if (o == null) return null;
  if (typeof o !== 'object') return undefined;
  const w = String(o.w || ''); const a = Math.floor(Number(o.a));
  if (!WHO.has(w) || !(a >= 18 && a <= 99)) return undefined;
  if (w === 'e') return { w, a, tp: [], sk: [], rc: '', cr: [] };       // Esquematizar: sem perfil de paquera
  const tp = setOf(o.tp, WANTS, 6);
  const sk = setOf(o.sk, WHO, 4);
  if (!sk.length) return undefined;
  const rc = String(o.rc || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, 40);
  if (w === 'c') {
    const g = String(o.g || ''); const rl = setOf(o.rl, GEN, 3); const ck = String(o.ck || '');
    if (!GEN.has(g) || !rl.length || !/^[0-9a-f]{16}$/.test(ck)) return undefined;
    return { w, a, tp, sk, rc, g, rl, ck };
  }
  const cr = setOf(o.cr, GEN, 3);
  if (sk.includes('c') && !cr.length) return undefined;           // aceita casal: diga com quem do casal se relaciona
  return { w, a, tp, sk, rc, cr };
}
const typ = (x) => (x.kind === 'c' ? 'c' : x.g);
/** Com quem cada um se relaciona, olhando para [other]: no casal, cada um por si; a pessoa sozinha, diante de um casal, usa cr. */
const rels = (x, other) => (x.kind === 'c' ? x.mb : [{ g: x.g, rl: other.kind === 'c' ? x.cr : x.rl }]);
/** Combinam: cada lado é o tipo que o outro procura, e existe pelo menos um par (um de cada lado) em que os dois se querem. */
/** Faixa de idade que os outros veem (a idade exata fica só no servidor e nunca sai). Faixas de 5 anos na fase em que a diferença
 *  pesa mais (jovem adulto, início de carreira e de relação) e de 10 anos depois; sempre com muita gente em cada uma. */
const BANDS = [[18, 24, '18–24'], [25, 29, '25–29'], [30, 34, '30–34'], [35, 44, '35–44'], [45, 54, '45–54'], [55, 99, '55+']];
function ageBand(a) { const n = Math.floor(Number(a)); const b = BANDS.find(([lo, hi]) => n >= lo && n <= hi); return b ? b[2] : ''; }

function fits(A, B) {
  if (!A.sk.includes(typ(B)) || !B.sk.includes(typ(A))) return false;
  return rels(A, B).some((ma) => rels(B, A).some((mb) => ma.rl.includes(mb.g) && mb.rl.includes(ma.g)));
}

function createRadar(opts = {}) {
  const now = opts.now || (() => Date.now());
  const rel = opts.rel || { matched: () => false, blocked: () => false };
  const bloq = opts.bloq || null;                  // contatos.js: quem eu bloqueei (aparece em cinza para mim)
  const near2 = (a, b) => !!(rel.approached && rel.approached(a, b));   // aproximação ligada: ela aceitou
  const grupos = opts.grupos || null;                                     // grupos de amigas: quem chegou ao ponto aparece colorido, só para o grupo
  const goingOf = opts.goingOf || (() => null);                          // apelido -> lugar para onde disse que vai (ou null)
  const hid = (a, b) => !!(rel.hidden && rel.hidden(a, b));             // recusou, ocultou ou o prazo venceu
  const ppl = new Map();       // apelido -> { lat, lng, at, nick, thumb, fn, fe, seed }

  function clean(s, n) { return String(s || '').replace(/[\u0000-\u001f\u007f<>]/g, '').trim().slice(0, n); }
  function rnd() { return crypto.randomBytes(4).readUInt32BE(0) / 0x100000000; }

  /** Entra no radar (ou renova). Exige GPS bom, apelido e foto de câmera (JPEG pequeno). */
  function on(p, o) {
    const lat = parseFloat(o.x), lng = parseFloat(o.y), acc = parseFloat(o.acc);
    if (!okLat(lat) || !okLng(lng)) return 400;
    if (!(acc <= MAX_ACC_M)) return 422;                                   // GPS ruim não conta
    const nick = clean(o.nick, 20); if (!nick) return 400;
    const vis = o.vis !== false;                                           // "Visível" (com foto) ou "Ponto" (sem foto)
    const rn = Number(o.r); const r = rn >= 100 ? 100 : rn >= 50 ? 50 : 25;    // alcance de visão: 25, 50 (padrão) ou 100 m (limite)
    const thumb = String(o.thumb || '');
    if (vis && (!/^data:image\/jpeg;base64,[A-Za-z0-9+/=]+$/.test(thumb) || thumb.length > MAX_THUMB)) return 400;
    if (!vis && thumb) return 400;                                         // ponto não manda foto
    if (o.adult !== true) return 403;                                      // só maiores de 18
    const pl = o.pl == null ? null : String(o.pl);
    if (pl !== null && !/^[0-9a-f]{12}$/.test(pl)) return 400;
    const sg = profile(o.sg); if (sg === undefined) return 400;
    if (sg && !vis) return 400;                                            // na versão por link, quem aparece aparece com foto
    if (o.bg === true && !ppl.has(p)) return 410;                          // segundo plano não cria presença nova: só o app aberto entra no radar
    let e = ppl.get(p);
    if (!e) {
      if (ppl.size >= MAX_PEOPLE) return 503;
      e = { fn: (rnd() * 2 - 1) * FIXED_M, fe: (rnd() * 2 - 1) * FIXED_M, seed: crypto.randomBytes(8).toString('hex') };
      ppl.set(p, e);
    }
    if (o.bg === true) { if (e.bg && now() - e.bg > BG_LIFE_MS) return 410; if (!e.bg) e.bg = now(); } else e.bg = 0;   // renovou com o app aberto: volta ao normal (410: passou de 30 min em segundo plano)
    const idle = o.bg === true && now() - e.bg > BG_VISIBLE_MS;            // inativo há mais de 30 min: vira ponto invisível (regras do botão Invisível)
    Object.assign(e, { lat, lng, at: now(), nick: idle ? 'x' : nick, thumb: idle ? '' : thumb, pl, idle, vis: idle ? false : vis, r, sg: idle ? null : sg, pub: pl === null ? true : (!idle && sg) ? o.pub === true : o.pub !== false });
    return 204;
  }
  function off(p) { ppl.delete(p); return 204; }

  /** Ponto borrado de [e] agora: o mesmo para todo mundo que olha na mesma janela de 5 s. */
  function blurred(e, t) {
    const h = crypto.createHash('sha256').update(e.seed + ':' + Math.floor(t / STEP_MS)).digest();
    const a = (h.readUInt32BE(0) / 0x100000000) * 2 * Math.PI, r = Math.sqrt(h.readUInt32BE(4) / 0x100000000) * HOP_M;
    return move(e.lat, e.lng, e.fn + r * Math.sin(a), e.fe + r * Math.cos(a));
  }

  /** Quem está a até 100 m de ([lat],[lng]). Só quem está ON recebe nome e foto. */
  // ----- versão por link: "entidades" (uma pessoa, ou um casal com os dois ON)
  // visível: com o app aberto, a posição precisa ter chegado há menos de 3 min; com a tela apagada (bg), vale por até 30 min
  // contados da ÚLTIMA POSIÇÃO ENVIADA (no navegador ela fica parada; no app Android segue chegando); o ponto invisível volta a exigir 3 min
  const fresh = (e, t) => !!e && t - e.at <= (e.bg && !e.idle ? BG_VISIBLE_MS : TTL_MS);
  const dead = (e, t) => (e.bg ? t - e.bg > BG_LIFE_MS : t - e.at > TTL_MS);
  function entities(t) {
    const out = []; const cps = new Map();
    for (const [q, e] of ppl) {
      if (!fresh(e, t) || !e.sg || e.sg.w === 'e') continue;                // Esquematizar nunca é candidato
      if (e.sg.w !== 'c') { out.push({ id: q, kind: 's', g: e.sg.w, a: e.sg.a, sk: e.sg.sk, tp: e.sg.tp, rl: e.sg.sk.filter((x) => GEN.has(x)), cr: e.sg.cr, lead: e, ents: [[q, e]] }); continue; }
      let l = cps.get(e.sg.ck); if (!l) { l = []; cps.set(e.sg.ck, l); } l.push([q, e]);
    }
    for (const l of cps.values()) {
      if (l.length !== 2) continue;                                        // só com os dois (e nunca com um terceiro)
      l.sort((x, y) => (x[0] < y[0] ? -1 : 1));
      const [a, b] = l.map((x) => x[1]);
      const sk = a.sg.sk.filter((x) => b.sg.sk.includes(x));              // o casal procura o que os dois aceitam
      if (!sk.length) continue;
      const tp = a.sg.tp.filter((x) => b.sg.tp.includes(x));
      out.push({ id: l[0][0], kind: 'c', sk, tp: tp.length ? tp : [...new Set([...a.sg.tp, ...b.sg.tp])], mb: [{ g: a.sg.g, rl: a.sg.rl, a: a.sg.a }, { g: b.sg.g, rl: b.sg.rl, a: b.sg.a }], lead: a, ents: l });
    }
    return out;
  }
  function entityOf(p, t, all) { return (all || entities(t)).find((x) => x.ents.some(([q]) => q === p)) || null; }
  /** O id que representa [p] agora: ele mesmo, ou o casal (quando os dois estão ON). null = casal esperando o par. */
  function entityId(p) {
    const t = now(); const e = ppl.get(p); if (!fresh(e, t) || !e.sg) return p;
    if (e.sg.w !== 'c') return p;
    const x = entityOf(p, t); return x ? x.id : null;
  }
  /** Quem recebe os avisos de [eid]: a pessoa, ou os dois do casal. */
  function members(eid) {
    const t = now(); const e = ppl.get(eid);
    if (fresh(e, t) && e.sg && e.sg.w === 'c') { const x = entityOf(eid, t); if (x) return x.ents.map(([q]) => q); }
    return [eid];
  }
  /** A foto do dia de [p] (a que ele tirou para entrar no radar), se está no radar agora. */
  function dayThumb(p) { const e = ppl.get(p); return e && fresh(e, now()) && e.vis && e.thumb ? e.thumb : ''; }
  /** A entidade tem mulher (sozinha, ou alguém do casal): é ela quem libera a aproximação. */
  function hasWoman(eid) { const x = entities(now()).find((y) => y.id === eid); return !!x && (x.kind === 'c' ? x.mb.some((m) => m.g === 'm') : x.g === 'm'); }
  /** 0 = não sou casal, 1 = casal esperando o par entrar, 2 = casal completo. */
  function coupleState(p) { const t = now(); const e = ppl.get(p); if (!fresh(e, t) || !e.sg || e.sg.w !== 'c') return 0; return entityOf(p, t) ? 2 : 1; }

  /**
   * Regra de dentro e fora (versão por link). Quem está no mesmo lugar sempre se vê.
   * Quem está dentro de um lugar só vê e só é visto por quem está fora se ligou "ver e ser visto por quem está fora" (pub).
   * Quem está fora vê os outros de fora, e de dentro só quem ligou isso.
   */
  function link(a, b) {
    if (a.pl && a.pl === b.pl) return true;
    return (a.pl ? a.pub === true : true) && (b.pl ? b.pub === true : true);
  }
  const sameIn = (a, b) => !!(a.pl && a.pl === b.pl);

  /** Pontos sem nome e sem foto: quem está invisível (ou no app antigo). Ninguém sabe quem é; só que tem gente ali. */
  function dots(p, lat, lng, t, skip, out) {
    const me = ppl.get(p);
    for (const [q, e] of ppl) {
      if (q === p || skip.has(q) || !fresh(e, t)) continue;
      if (e.sg && e.vis) continue;                                         // quem está aberto aparece com foto (para quem combina)
      if (me && !link(me, e) && (e.pl && e.pub !== true)) continue;        // só some se a OUTRA pessoa pediu para não ser vista
      if (meters(lat, lng, e.lat, e.lng) > (me && sameIn(me, e) ? 2 * VIEW_M : VIEW_M)) continue;
      const [bl, bo] = blurred(e, t); const [ex, ny] = offset(lat, lng, bl, bo);
      const o = { id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: e.pl ? 1 : 0, ph: 0 };
      if (goingOf(q)) o.go = 1;                                            // "vou pra lá": ponto indo para um lugar (1 h)
      if (me && me.pl && e.pl === me.pl) o.pl = e.pl;                      // no mesmo lugar que eu: o ponto fica dentro dele
      out.push(o);
    }
    return out;
  }

  /**
   * Camada dos grupos: quem do MEU grupo já chegou ao ponto de encontro aparece com a cor do grupo e o apelido, só para
   * os outros membros. Nunca foto. Vale o bloqueio. Antes de chegar, a pessoa aparece como qualquer outra.
   */
  function groupLayer(p, lat, lng, t, out) {
    if (!grupos) return out;
    const me = ppl.get(p);
    for (const g of grupos.of(p)) {
      if (t < g.from || t > g.to) continue;
      for (const [q, nick] of g.members) {
        if (q === p) continue;
        const e = ppl.get(q); if (!fresh(e, t) || rel.blocked(p, q)) continue;
        if (meters(e.lat, e.lng, g.lat, g.lng) > g.r) continue;            // ainda não chegou ao ponto
        if (meters(lat, lng, e.lat, e.lng) > (me && sameIn(me, e) ? 2 * VIEW_M : VIEW_M)) continue;   // a mesma regra de distância do app
        const eid = entityId(q) || q;
        let o = out.find((x) => x.id === eid);
        if (!o) {
          const [bl, bo] = blurred(e, t); const [ex, ny] = offset(lat, lng, bl, bo);
          o = { id: eid, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: e.pl ? 1 : 0, ph: 0 }; out.push(o);
        }
        if (o.ph && !o.m && !o.ex && !o.bk) { for (const f of ['th', 'th2', 'w', 'tp', 'sk', 'a', 'mb', 'cr', 'nick', 'rc']) delete o[f]; o.ph = 0; }   // amiga do grupo: sem perfil de paquera
        o.gr = g.id; o.gc = g.color; o.gn = nick; if (e.vis && e.thumb) o.gth = e.thumb;   // a foto do DIA (tirada na hora), só para o grupo
      }
    }
    return out;
  }

  /**
   * Quem é Esquematizador(a) aparece para quem está aberto, com as MESMAS regras de visualização das outras pessoas
   * (alcance, dentro e fora, bloqueio, ocultar) e a marca ex:1, mas sem perfil e SEM poder ser chamada: não vira candidata
   * (sees() é falso, então nem esquema nem foto de corpo inteiro). Só a foto pequena, sem nome e sem dados.
   */
  /** Quem EU bloqueei e está por perto aparece em cinza, só para mim (com a foto em preto e branco, e só dá para desbloquear). */
  function blockLayer(p, lat, lng, t, out) {
    if (!bloq) return out;
    const me = ppl.get(p); if (!me) return out;
    for (const [q, e] of ppl) {
      if (q === p || !fresh(e, t) || !e.sg || !bloq.blockedBy(p, q)) continue;
      if (meters(lat, lng, e.lat, e.lng) > (sameIn(me, e) ? 2 * VIEW_M : VIEW_M)) continue;
      const eid = entityId(q) || q;
      for (let k = out.length - 1; k >= 0; k--) if (out[k].id === eid || out[k].id === q) out.splice(k, 1);   // some como pessoa: só fica o cinza
      const [bl, bo] = blurred(e, t); const [ex, ny] = offset(lat, lng, bl, bo);
      out.push({ id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: e.pl ? 1 : 0, ph: 1, th: e.thumb || '', bk: 1 });
    }
    return out;
  }
  function exLayer(p, lat, lng, t, out) {
    const me = ppl.get(p); if (!me) return out;
    for (const [q, e] of ppl) {
      if (q === p || !fresh(e, t) || !e.sg || e.sg.w !== 'e' || !e.vis || !e.thumb) continue;
      if (rel.blocked(p, q) || hid(p, q) || !link(me, e)) continue;
      if (meters(lat, lng, e.lat, e.lng) > (sameIn(me, e) ? 2 * VIEW_M : VIEW_M)) continue;
      if (out.some((o) => o.id === q)) continue;
      const [bl, bo] = blurred(e, t); const [ex, ny] = offset(lat, lng, bl, bo);
      out.push({ id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: e.pl ? 1 : 0, ph: 1, th: e.thumb, ex: 1 });
    }
    return out;
  }
  /**
   * Modo Esquematizar: quem só apresenta amigos vê UMA coisa: a foto pequena de quem combina com o AMIGO escolhido
   * ([forId], que precisa estar num grupo com ele e no radar agora). Sem nome, sem idade, sem perfil. Dá para apontar
   * uma pessoa (id) para o amigo; o resto é com o amigo (ver apresenta.js).
   */
  function nearEx(p, lat, lng, t, forId) {
    const out = [];
    if (!forId || !grupos || !grupos.mates(p, forId)) return out;
    const all = entities(t); const F = entityOf(forId, t, all);
    if (!F || F.kind === 'c') return out;                                  // só amigo individual
    for (const E of all) {
      if (E === F || rel.blocked(F.id, E.id) || hid(F.id, E.id) || rel.matched(F.id, E.id)) continue;
      const L = E.lead;
      if (!fits(F, E) || !link(F.lead, L)) continue;
      if (meters(lat, lng, L.lat, L.lng) > VIEW_M || meters(F.lead.lat, F.lead.lng, L.lat, L.lng) > 2 * VIEW_M) continue;
      const [bl, bo] = blurred(L, t); const [ex, ny] = offset(lat, lng, bl, bo);
      const o = { id: E.id, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: L.pl ? 1 : 0, ph: 1, th: E.kind === 'c' ? E.ents[0][1].thumb : L.thumb };
      if (E.kind === 'c') o.th2 = E.ents[1][1].thumb;
      out.push(o);
    }
    return out;
  }
  /** [p] pode receber apresentação agora: está no radar, é uma pessoa (não casal, não Esquematizar). */
  function introOk(p) { const e = ppl.get(p); return !!(e && fresh(e, now()) && e.sg && e.sg.w !== 'c' && e.sg.w !== 'e'); }
  const nickOf = (p) => { const e = ppl.get(p); return e ? e.nick : ''; };
  /** Fotos pequenas da entidade [eid] (uma, ou duas se for casal). */
  function thumbsOf(eid) { const x = entities(now()).find((y) => y.id === eid); return x ? x.ents.map(([, e]) => e.thumb).slice(0, 2) : []; }

  function nearSg(p, lat, lng, t) {
    const me = ppl.get(p);
    const all = entities(t); const V = entityOf(p, t, all); if (!V) return dots(p, lat, lng, t, new Set(), []);
    const out = []; const busy = rel.active ? rel.active(V.id) : null;
    for (const E of all) {
      if (E === V || rel.blocked(V.id, E.id) || hid(V.id, E.id)) continue;
      const L = E.lead; const esq = rel.matched(V.id, E.id); const ap = esq && near2(V.id, E.id);
      if (busy && E.id !== busy) {                                         // em esquema: todo o resto vira ponto; só você e a pessoa aparecem
        if (meters(lat, lng, L.lat, L.lng) <= VIEW_M) {
          const [bl, bo] = blurred(L, t); const [ex, ny] = offset(lat, lng, bl, bo);
          for (const [q] of E.ents) if (q !== p) out.push({ id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: L.pl ? 1 : 0, ph: 0 });
        }
        continue;
      }
      if (!esq && !link(me, L)) {                                          // dentro e fora (quem deu esquema continua se vendo)
        // eu estou dentro "só aqui dentro" e a pessoa não se opõe (está fora ou ligou "dentro e fora"): vira ponto sem nome e sem foto
        if (!(L.pl && L.pub !== true) && meters(lat, lng, L.lat, L.lng) <= VIEW_M && !rel.blocked(V.id, E.id) && !hid(V.id, E.id)) {
          const [bl, bo] = blurred(L, t); const [ex, ny] = offset(lat, lng, bl, bo);
          for (const [q] of E.ents) if (q !== p) out.push({ id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: L.pl ? 1 : 0, ph: 0 });
        }
        continue;
      }
      if (meters(lat, lng, L.lat, L.lng) > (sameIn(me, L) ? 2 * VIEW_M : VIEW_M)) continue;
      if (!fits(V, E)) continue;
      const [bl, bo] = ap ? [L.lat, L.lng] : blurred(L, t); const [ex, ny] = offset(lat, lng, bl, bo);   // ponto exato só depois do sim dela
      const o = { id: E.id, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: L.pl ? 1 : 0, ph: 1, w: typ(E), tp: E.tp, sk: E.sk };
      if (E.kind === 'c') {
        let [[, a], [, b]] = E.ents; let mb = E.mb;
        if (b.sg.g === 'm' && a.sg.g !== 'm') { [a, b] = [b, a]; mb = [mb[1], mb[0]]; }      // ela primeiro
        o.th = a.thumb; o.th2 = b.thumb; o.mb = mb.map((m) => Object.assign({}, m, { a: ageBand(m.a) }));
        if (esq) o.nick = a.nick + ' & ' + b.nick;                         // nome só depois do esquema
        if (ap) o.rc = [a.sg.rc, b.sg.rc].filter(Boolean).join(' / ');   // como reconhecer: só depois do sim dela
      } else {
        o.th = L.thumb; o.a = ageBand(E.a); if (E.sk.includes('c')) o.cr = E.cr;
        if (esq) o.nick = L.nick;                                          // nome só depois do esquema
        if (ap) o.rc = L.sg.rc;                                          // como reconhecer: só depois do sim dela
      }
      if (ap) o.m = 1;                                                    // m=1: ponto exato (e a linha no mapa)
      if (E.ents.some(([q]) => goingOf(q))) o.go = 1;
      if (me.pl && L.pl === me.pl) o.pl = L.pl;                           // no mesmo lugar que eu: desenho dentro dele
      out.push(o);
    }
    return dots(p, lat, lng, t, new Set(all.flatMap((x) => x.ents.map(([q]) => q))), out);
  }

  function near(p, lat, lng, forId) {
    if (!okLat(lat) || !okLng(lng)) return null;
    const t = now(); const me = ppl.get(p); const out = [];
    if (fresh(me, t) && me.sg && me.sg.w === 'e') return okLat(lat) && okLng(lng) ? nearEx(p, lat, lng, t, forId) : null;
    if (fresh(me, t) && me.sg && rel.active && rel.active(entityId(p))) return blockLayer(p, lat, lng, t, nearSg(p, lat, lng, t));   // em esquema: sem camadas de grupo
    if (fresh(me, t) && me.sg) return groupLayer(p, lat, lng, t, exLayer(p, lat, lng, t, blockLayer(p, lat, lng, t, nearSg(p, lat, lng, t))));
    for (const [q, e] of ppl) {
      if (dead(e, t)) { ppl.delete(q); continue; }
      if (!fresh(e, t)) continue;                                           // sem GPS chegando: não aparece
      if (q === p) continue;
      if (rel.blocked(p, q)) continue;
      const mine = fresh(me, t) ? me : null;
      if (e.sg && e.sg.w === 'e') continue;                                // Esquematizar não aparece nem como ponto
      if (e.sg) {                                                          // quem usa o sinal: para quem está invisível, é só um ponto
        if (mine && !link(mine, e) && e.pl && e.pub !== true) continue;   // só some se a OUTRA pessoa pediu para não ser vista
        if (meters(lat, lng, e.lat, e.lng) > (mine && sameIn(mine, e) ? 2 * VIEW_M : VIEW_M)) continue;
        const [bl, bo] = blurred(e, t); const [ex, ny] = offset(lat, lng, bl, bo);
        const o = { id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: e.pl ? 1 : 0, ph: 0 };
        if (mine && mine.pl && e.pl === mine.pl) o.pl = e.pl;
        out.push(o);
        continue;
      }
      const esq = false;
      const same = !!(mine && e.pl && mine.pl === e.pl);                   // os dois dentro do mesmo lugar: todos se veem
      // fora de um lugar, só dentro do menor alcance entre os dois (quem não está ON vê pontos a até 50 m)
      const lim = same ? VIEW_M : Math.min(mine ? mine.r : 50, e.r);
      if (meters(lat, lng, e.lat, e.lng) > lim) continue;
      // privado dentro de um lugar: só quem está no mesmo lugar vê
      if (e.pl && e.pub === false && !(me && fresh(me, t) && me.pl === e.pl)) continue;
      // deu esquema: os dois se veem no ponto exato; para todo o resto, o ponto borrado
      const [bl, bo] = esq ? [e.lat, e.lng] : blurred(e, t); const [ex, ny] = offset(lat, lng, bl, bo);
      const o = { id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: e.pl ? 1 : 0 };
      // quem vê é visto: foto e nome só entre quem aparece com foto (ou está no mesmo lugar)
      if (same || (mine && mine.vis && e.vis)) { o.nick = e.nick; o.th = e.thumb; o.ph = 1; } else o.ph = 0;
      out.push(o);
    }
    for (const o of out) if (goingOf(o.id)) o.go = 1;                       // "vou pra lá"
    return out;
  }
  function tick() { const t = now(); for (const [q, e] of ppl) if (dead(e, t)) ppl.delete(q); }
  /** A tela apagou (ou o app foi para segundo plano): vale por BG_VISIBLE_MS visível e BG_LIFE_MS ativa. Devolve 204, ou 404 se não está no radar. */
  function background(p) { const e = ppl.get(p); if (!e || dead(e, now())) return 404; if (!e.bg) e.bg = now(); return 204; }
  function count() { return ppl.size; }
  /** Está no radar agora (para só aceitar interesse em quem existe e combina). */
  function sees(p, q) {
    const t = now(); const all = entities(t); const V = entityOf(p, t, all); const E = all.find((x) => x.id === q);
    return !!(V && E && V !== E && fits(V, E) && !rel.blocked(V.id, E.id) && !hid(V.id, E.id) && link(ppl.get(p), E.lead) && meters(V.lead.lat, V.lead.lng, E.lead.lat, E.lead.lng) <= 2 * VIEW_M);
  }
  return { on, off, background, near, tick, count, sees, entityId, members, coupleState, hasWoman, dayThumb, introOk, nickOf, thumbsOf, _ppl: ppl, _blurred: blurred };
}

module.exports = { createRadar, ageBand, VIEW_M, HOP_M, FIXED_M };
