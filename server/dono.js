'use strict';
/*
 * Painel do dono do lugar (e do gerente): /v1/dono (página) e /v1/dono/* (JSON).
 * A sessão vai no cabeçalho "authorization: Bearer <código>", nunca na URL.
 */
const fs = require('fs');
const path = require('path');

const BODY_MAX = 200 * 1024;            // cabe a logo (até 120 KB) em base64

function dono({ acct, places, json, bad, ipLimited }) {
  const html = fs.readFileSync(path.join(__dirname, 'dono.html'), 'utf8');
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
        'content-security-policy': "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; base-uri 'none'; form-action 'none'" });
      return res.end(html);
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
    if (req.method === 'GET' && sub === 'movimento') {
      const id = u.searchParams.get('id') || ''; if (!acct.canEdit(me, id)) return fail(res, 403, 'permissao');
      if (!acct.planOf(id)) return fail(res, 402, 'plano');
      return json(res, 200, places.stats(id));
    }
    if (req.method !== 'POST') return bad(res, 404, 'nao');
    return readJson(req, res, (b) => {
      const done = (code, extra) => { acct.save(); places.save(); res.writeHead(code, { 'cache-control': 'no-store' }); res.end(); return extra; };
      if (sub === 'reivindicar') { const c = acct.claimPlace(me, String(b.id || ''), b.contato); return c === 204 ? done(204) : fail(res, c, 'pedido'); }
      if (sub === 'local') {
        const r = acct.addPlace(me, b.n, num(b.lat), num(b.lng), b.contato);
        return r.code === 200 ? (acct.save(), places.save(), json(res, 200, { id: r.id })) : fail(res, r.code, r.why || 'pedido');
      }
      if (sub === 'editar') {
        const r = acct.edit(me, String(b.id || ''), b.n, num(b.lat), num(b.lng));
        return r.code === 204 ? done(204) : fail(res, r.code, r.why || 'pedido');
      }
      if (sub === 'plano') { const c = acct.choosePlan(me, String(b.id || ''), String(b.plan || '')); return c === 204 ? done(204) : fail(res, c, 'pedido'); }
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
