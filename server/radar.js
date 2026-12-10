'use strict';
/*
 * Radar local do PWA: quem está ON aparece para quem está a até 100 m, SÓ NA MEMÓRIA (some em 3 minutos sem renovar).
 * Nada vai para o disco. Ninguém recebe a posição exata de ninguém: o servidor devolve um ponto BORRADO (desvio fixo da
 * sessão de até 35 m + um salto novo a cada 5 s dentro de 20 m). Quem não está ON vê só pontos, sem nome nem foto.
 */
const crypto = require('crypto');

const TTL_MS = 3 * 60_000;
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

function createRadar(opts = {}) {
  const now = opts.now || (() => Date.now());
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
    let e = ppl.get(p);
    if (!e) {
      if (ppl.size >= MAX_PEOPLE) return 503;
      e = { fn: (rnd() * 2 - 1) * FIXED_M, fe: (rnd() * 2 - 1) * FIXED_M, seed: crypto.randomBytes(8).toString('hex') };
      ppl.set(p, e);
    }
    Object.assign(e, { lat, lng, at: now(), nick, thumb, pl, vis, r, pub: pl === null ? true : o.pub !== false });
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
  function near(p, lat, lng) {
    if (!okLat(lat) || !okLng(lng)) return null;
    const t = now(); const me = ppl.get(p); const out = [];
    for (const [q, e] of ppl) {
      if (t - e.at > TTL_MS) { ppl.delete(q); continue; }
      if (q === p) continue;
      const mine = me && t - me.at <= TTL_MS ? me : null;
      const same = !!(mine && e.pl && mine.pl === e.pl);                   // os dois dentro do mesmo lugar: todos se veem
      // fora de um lugar, só dentro do menor alcance entre os dois (quem não está ON vê pontos a até 50 m)
      const lim = same ? VIEW_M : Math.min(mine ? mine.r : 50, e.r);
      if (meters(lat, lng, e.lat, e.lng) > lim) continue;
      // privado dentro de um lugar: só quem está no mesmo lugar vê
      if (e.pl && e.pub === false && !(me && t - me.at <= TTL_MS && me.pl === e.pl)) continue;
      const [bl, bo] = blurred(e, t); const [ex, ny] = offset(lat, lng, bl, bo);
      const o = { id: q, e: Math.round(ex * 10) / 10, n: Math.round(ny * 10) / 10, in: e.pl ? 1 : 0 };
      // quem vê é visto: foto e nome só entre quem aparece com foto (ou está no mesmo lugar)
      if (same || (mine && mine.vis && e.vis)) { o.nick = e.nick; o.th = e.thumb; o.ph = 1; } else o.ph = 0;
      out.push(o);
    }
    return out;
  }
  function tick() { const t = now(); for (const [q, e] of ppl) if (t - e.at > TTL_MS) ppl.delete(q); }
  function count() { return ppl.size; }
  return { on, off, near, tick, count, _ppl: ppl, _blurred: blurred };
}

module.exports = { createRadar, VIEW_M, HOP_M, FIXED_M };
