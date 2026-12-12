'use strict';
/*
 * Painel do dono do lugar (e do gerente): /v1/dono (página) e /v1/dono/* (JSON).
 * A sessão vai no cabeçalho "authorization: Bearer <código>", nunca na URL.
 */
const fs = require('fs');
const path = require('path');

const BODY_MAX = 200 * 1024;            // cabe a logo (até 120 KB) em base64
const cepCache = new Map();

/** CEP -> posição. Primeiro a BrasilAPI (às vezes já traz a coordenada); senão o endereço do ViaCEP no OpenStreetMap. */
async function cepLookup(cep) {
  if (cepCache.has(cep)) return cepCache.get(cep);
  const get = async (u, h) => { const ac = new AbortController(); const tm = setTimeout(() => ac.abort(), 6000); try { const r = await fetch(u, { signal: ac.signal, headers: { 'user-agent': 'EsquemaOn/1.0 (painel de lugares)', ...(h || {}) } }); return r.ok ? await r.json() : null; } catch (_) { return null; } finally { clearTimeout(tm); } };
  let end = null, lat = NaN, lng = NaN;
  const b = await get(`https://brasilapi.com.br/api/cep/v2/${cep}`);
  if (b) { end = [b.street, b.neighborhood, b.city, b.state].filter(Boolean).join(', '); const c = b.location && b.location.coordinates; if (c) { lat = parseFloat(c.latitude); lng = parseFloat(c.longitude); } }
  if (!end) { const v = await get(`https://viacep.com.br/ws/${cep}/json/`); if (v && !v.erro) end = [v.logradouro, v.bairro, v.localidade, v.uf].filter(Boolean).join(', '); }
  if (!end) return null;
  if (!(Math.abs(lat) <= 90 && Math.abs(lng) <= 180) || (lat === 0 && lng === 0)) {
    const n = await get(`https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=br&q=${encodeURIComponent(end)}`, { 'accept-language': 'pt-BR' });
    if (n && n[0]) { lat = parseFloat(n[0].lat); lng = parseFloat(n[0].lon); }
  }
  const out = { end, lat: Math.abs(lat) <= 90 ? Math.round(lat * 1e5) / 1e5 : null, lng: Math.abs(lng) <= 180 ? Math.round(lng * 1e5) / 1e5 : null };
  if (cepCache.size > 2000) cepCache.clear(); cepCache.set(cep, out); return out;
}

/** Rua + cidade + estado -> posição (OpenStreetMap), para quem não sabe o CEP. */
async function endLookup(rua, cidade, uf) {
  const q = [rua, cidade, uf, 'Brasil'].filter(Boolean).join(', '); const ck = 'e:' + q.toLowerCase();
  if (cepCache.has(ck)) return cepCache.get(ck);
  const ac = new AbortController(); const tm = setTimeout(() => ac.abort(), 6000); let n = null;
  try { const r = await fetch(`https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=br&q=${encodeURIComponent(q)}`, { signal: ac.signal, headers: { 'user-agent': 'EsquemaOn/1.0 (painel de lugares)', 'accept-language': 'pt-BR' } }); n = r.ok ? await r.json() : null; } catch { n = null; } finally { clearTimeout(tm); }
  if (!n || !n[0]) return null;
  const out = { end: String(n[0].display_name || q).slice(0, 160), lat: Math.round(parseFloat(n[0].lat) * 1e5) / 1e5, lng: Math.round(parseFloat(n[0].lon) * 1e5) / 1e5 };
  if (cepCache.size > 2000) cepCache.clear(); cepCache.set(ck, out); return out;
}

function dono(opts) {
  const { acct, places, json, bad, ipLimited } = opts;
  const html = fs.readFileSync(path.join(__dirname, 'dono.html'), 'utf8');
  const qrjs = fs.readFileSync(path.join(__dirname, 'qr.js'));
  const readJson = (req, res, cb) => {
    const chunks = []; let n = 0, dead = false;
    req.on('data', (c) => { n += c.length; if (n > BODY_MAX) { dead = true; bad(res, 413, 'grande'); req.destroy(); } else chunks.push(c); });
    req.on('end', () => { if (dead) return; try { const o = JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}'); cb(o && typeof o === 'object' ? o : {}); } catch (_) { bad(res, 400, 'json'); } });
  };
  const fail = (res, code, err) => json(res, code, { err: err || 'erro' });
  const num = (v) => (typeof v === 'number' && isFinite(v) ? v : NaN);

  return (req, res, u) => {
    if (req.method === 'GET' && u.pathname === '/v1/dono') {
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store', 'x-frame-options': 'DENY', 'x-content-type-options': 'nosniff',
        'content-security-policy': "default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; base-uri 'none'; form-action 'none'" });
      return res.end(html);
    }
    if (req.method === 'GET' && u.pathname === '/v1/dono/qr.js') {          // gerador de QR (qrcode-generator, Kazuhiko Arase, licença MIT)
      res.writeHead(200, { 'content-type': 'text/javascript; charset=utf-8', 'cache-control': 'public, max-age=86400', 'x-content-type-options': 'nosniff' }); return res.end(qrjs);
    }
    const sub = u.pathname.slice('/v1/dono/'.length);
    const auth = String(req.headers.authorization || ''); const token = auth.startsWith('Bearer ') ? auth.slice(7) : '';

    if (req.method === 'POST' && (sub === 'registrar' || sub === 'entrar')) {
      if (ipLimited(req)) return bad(res, 429, 'devagar');
      return readJson(req, res, (b) => {
        const r = sub === 'registrar' ? acct.register(b) : acct.login(b.login, b.pass);
        if (r.err) return fail(res, r.err === 'espere' ? 429 : r.err === 'dados' ? 401 : r.err === 'existe' ? 409 : 400, r.err);
        acct.save(); return json(res, 200, { token: r.token, me: r.me });
      });
    }
    const me = acct.userOf(token); if (!me) return fail(res, 401, 'entrar');
    if (ipLimited(req)) return bad(res, 429, 'devagar');

    if (req.method === 'POST' && sub === 'sair') { acct.logout(token); acct.save(); return json(res, 200, {}); }
    if (req.method === 'GET' && sub === 'eu') return json(res, 200, acct.overview(me));
    if (req.method === 'GET' && sub === 'buscar') return json(res, 200, acct.search(u.searchParams.get('q')));
    if (req.method === 'GET' && sub === 'endereco') {
      const g = (k) => String(u.searchParams.get(k) || '').replace(/[\u0000-\u001f<>]/g, ' ').trim().slice(0, 80);
      const rua = g('rua'), cidade = g('cidade'), uf = g('uf').toUpperCase();
      if (cidade.length < 2 || !/^[A-Z]{2}$/.test(uf)) return fail(res, 400, 'endereco');
      (opts.endLookup || endLookup)(rua, cidade, uf).then((r) => (r ? json(res, 200, r) : fail(res, 404, 'endereco'))).catch(() => fail(res, 502, 'endereco'));
      return;
    }
    if (req.method === 'GET' && sub === 'cep') {
      const c = String(u.searchParams.get('c') || '').replace(/\D/g, ''); if (c.length !== 8) return fail(res, 400, 'cep');
      (opts.cepLookup || cepLookup)(c).then((r) => (r ? json(res, 200, r) : fail(res, 404, 'cep'))).catch(() => fail(res, 502, 'cep'));
      return;
    }
    if (req.method === 'GET' && sub === 'movimento') {
      const id = u.searchParams.get('id') || ''; if (!acct.canEdit(me, id)) return fail(res, 403, 'permissao');
      if (!acct.planOf(id)) return fail(res, 402, 'plano');
      return json(res, 200, places.stats(id));
    }
    if (req.method !== 'POST') return bad(res, 404, 'nao');
    return readJson(req, res, (b) => {
      const done = (code, extra) => { acct.save(); places.save(); res.writeHead(code, { 'cache-control': 'no-store' }); res.end(); return extra; };
      if (sub === 'cupom') {
        const c = acct.redeem(me, String(b.id || ''), b.codigo);
        return c === 204 ? done(204) : fail(res, c, { 404: 'cupom', 409: 'cupom_usado', 410: 'cupom_vencido', 429: 'devagar', 400: 'cupom_festa' }[c] || 'pedido');
      }
      if (sub === 'reivindicar') { const c = acct.claimPlace(me, String(b.id || ''), b.contato); return c === 204 ? done(204) : fail(res, c, 'pedido'); }
      if (sub === 'local') {
        const ev = b.from != null ? { from: num(b.from), until: num(b.until), plan: String(b.plano || 'festa'), info: b.info, link: b.link } : null;
        const r = acct.addPlace(me, b.n, num(b.lat), num(b.lng), b.contato, ev);
        return r.code === 200 ? (acct.save(), places.save(), json(res, 200, { id: r.id })) : fail(res, r.code, r.why || 'pedido');
      }
      if (sub === 'editar') {
        const r = acct.edit(me, String(b.id || ''), b.n, num(b.lat), num(b.lng));
        return r.code === 204 ? done(204) : fail(res, r.code, r.why || (r.code === 402 ? 'plano' : 'pedido'));
      }
      if (sub === 'plano') { const c = acct.choosePlan(me, String(b.id || ''), String(b.plan || ''), b.from != null ? { from: num(b.from), until: num(b.until) } : null); return c === 204 ? done(204) : fail(res, c, 'pedido'); }
      if (sub === 'festa') { const r = acct.setEventInfo(me, String(b.id || ''), b.info, b.link); return r.code === 204 ? done(204) : fail(res, r.code, r.why || 'pedido'); }
      if (sub === 'raio') { const c = acct.setRad(me, String(b.id || ''), b.r); return c === 204 ? done(204) : fail(res, c, 'raio'); }
      if (sub === 'marca') {
        const r = acct.setBrand(me, String(b.id || ''), b.col, b.logo === null ? null : b.logo);
        return r.code === 204 ? done(204) : fail(res, r.code, 'marca');
      }
      if (sub === 'equipe') { const r = acct.addStaff(me, b); acct.save(); return r.ok ? json(res, 200, {}) : fail(res, r.err === 'existe' ? 409 : 400, r.err); }
      if (sub === 'equipe/remover') { const ok = acct.removeStaff(me, String(b.user || '')); acct.save(); return ok ? json(res, 200, {}) : fail(res, 404, 'nao'); }
      return bad(res, 404, 'nao');
    });
  };
}

module.exports = { dono };
