'use strict';
/*
 * Avisos no celular com a tela apagada ou o navegador fechado (Web Push, sem biblioteca): VAPID (ES256) + conteúdo cifrado (RFC 8291, aes128gcm).
 *  - O aparelho é o mesmo hash do token usado em contatos.js; o aviso vai para todas as inscrições dele.
 *  - O conteúdo cifrado leva só o TIPO do aviso (ex.: "int"), nunca nome, foto ou posição. O texto é montado no aparelho.
 *  - TTL de 30 min: se o celular estiver sem rede, o aviso ainda chega; depois disso expira.
 *  - Inscrições vencidas (404/410) são apagadas. Guarda em push.json (se houver pasta de dados): VAPID e inscrições.
 */
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const https = require('https');

const TTL_S = 30 * 60;
const MAX_SUBS = 3;
const MIN_GAP_MS = 15_000;               // no máximo um aviso do mesmo tipo a cada 15 s por aparelho
const b64u = (b) => Buffer.from(b).toString('base64url');
const fromB64u = (s) => Buffer.from(String(s), 'base64url');

function createWebPush(opts = {}) {
  const now = opts.now || (() => Date.now());
  const subject = opts.subject || 'https://srv2189090.hstgr.cloud';
  const file = opts.dataDir ? path.join(opts.dataDir, 'push.json') : null;
  const post = opts.post || defaultPost;
  let vapid = null; const subs = new Map(); const last = new Map();

  if (file) { try { const d = JSON.parse(fs.readFileSync(file, 'utf8')); vapid = d.vapid || null; for (const [k, v] of Object.entries(d.subs || {})) subs.set(k, v); } catch (_) { /* primeira vez */ } }
  if (!vapid) {
    const { privateKey, publicKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
    vapid = { priv: privateKey.export({ format: 'jwk' }), pub: b64u(publicKey.export({ format: 'der', type: 'spki' }).subarray(-65)) };
    save();
  }
  const privKey = crypto.createPrivateKey({ key: vapid.priv, format: 'jwk' });
  function save() {
    if (!file) return;
    const o = { vapid, subs: Object.fromEntries(subs) };
    try { fs.mkdirSync(path.dirname(file), { recursive: true }); fs.writeFileSync(file + '.tmp', JSON.stringify(o), { mode: 0o600 }); fs.renameSync(file + '.tmp', file); } catch (e) { console.error('push: não gravei', e.message); }
  }

  function jwt(aud) {
    const h = b64u(JSON.stringify({ typ: 'JWT', alg: 'ES256' })); const p = b64u(JSON.stringify({ aud, exp: Math.floor(now() / 1000) + 12 * 3600, sub: subject }));
    const sig = crypto.sign('sha256', Buffer.from(h + '.' + p), { key: privKey, dsaEncoding: 'ieee-p1363' });
    return h + '.' + p + '.' + b64u(sig);
  }

  /** RFC 8291: cifra [payload] para a inscrição [sub] ({ p256dh, auth }). */
  function encrypt(sub, payload) {
    const ua = fromB64u(sub.p256dh); const auth = fromB64u(sub.auth);
    const ecdh = crypto.createECDH('prime256v1'); const asPub = ecdh.generateKeys(); const secret = ecdh.computeSecret(ua);
    const salt = crypto.randomBytes(16);
    const ikm = Buffer.from(crypto.hkdfSync('sha256', secret, auth, Buffer.concat([Buffer.from('WebPush: info\0'), ua, asPub]), 32));
    const cek = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: aes128gcm\0'), 16));
    const nonce = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: nonce\0'), 12));
    const c = crypto.createCipheriv('aes-128-gcm', cek, nonce);
    const ct = Buffer.concat([c.update(Buffer.concat([Buffer.from(payload), Buffer.from([2])])), c.final(), c.getAuthTag()]);
    const rs = Buffer.alloc(4); rs.writeUInt32BE(4096);
    return Buffer.concat([salt, rs, Buffer.from([asPub.length]), asPub, ct]);
  }

  function valid(s) {
    if (!s || typeof s !== 'object' || typeof s.endpoint !== 'string' || !s.keys) return null;
    let u; try { u = new URL(s.endpoint); } catch (_) { return null; }
    if (u.protocol !== 'https:' || s.endpoint.length > 600) return null;
    const p = String(s.keys.p256dh || ''), a = String(s.keys.auth || '');
    if (fromB64u(p).length !== 65 || fromB64u(a).length !== 16) return null;
    return { endpoint: s.endpoint, p256dh: p, auth: a };
  }
  function add(dk, s) {
    const v = valid(s); if (!dk || !v) return 400;
    const l = (subs.get(dk) || []).filter((x) => x.endpoint !== v.endpoint); l.push({ ...v, at: now() });
    subs.set(dk, l.slice(-MAX_SUBS)); save(); return 204;
  }
  function remove(dk) { if (subs.delete(dk)) save(); return 204; }
  const has = (dk) => (subs.get(dk) || []).length > 0;

  /** Manda o aviso do tipo [kind] ao aparelho [dk]. */
  async function send(dk, kind) {
    const l = subs.get(dk); if (!l || !l.length) return 0;
    const key = dk + kind; if (now() - (last.get(key) || 0) < MIN_GAP_MS) return 0; last.set(key, now());
    if (last.size > 5000) for (const [k, t] of last) if (now() - t > MIN_GAP_MS) last.delete(k);
    let ok = 0; const payload = JSON.stringify({ k: kind });
    for (const s of [...l]) {
      const aud = new URL(s.endpoint).origin;
      const headers = { authorization: 'vapid t=' + jwt(aud) + ', k=' + vapid.pub, 'content-encoding': 'aes128gcm', 'content-type': 'application/octet-stream', ttl: String(TTL_S), urgency: 'high' };
      try {
        const code = await post(s.endpoint, headers, encrypt(s, payload));
        if (code === 404 || code === 410) { const left = (subs.get(dk) || []).filter((x) => x.endpoint !== s.endpoint); if (left.length) subs.set(dk, left); else subs.delete(dk); save(); } else if (code >= 200 && code < 300) ok++;
      } catch (_) { /* sem rede agora: o próximo aviso tenta de novo */ }
    }
    return ok;
  }
  return { publicKey: vapid.pub, add, remove, has, send, _encrypt: encrypt, _jwt: jwt };
}

function defaultPost(endpoint, headers, body) {
  return new Promise((ok, no) => {
    const u = new URL(endpoint);
    const r = https.request({ method: 'POST', hostname: u.hostname, port: u.port || 443, path: u.pathname + u.search, headers: { ...headers, 'content-length': body.length }, timeout: 8000 }, (res) => { res.resume(); res.on('end', () => ok(res.statusCode)); });
    r.on('timeout', () => r.destroy(new Error('tempo'))); r.on('error', no); r.end(body);
  });
}

module.exports = { createWebPush };
