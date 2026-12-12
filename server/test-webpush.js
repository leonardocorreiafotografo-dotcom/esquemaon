'use strict';
// Web Push: cifragem (RFC 8291), VAPID, inscrições e envio — sem rede (post simulado).
const assert = require('assert'); const crypto = require('crypto');
const { createWebPush } = require('./webpush.js');
const b64u = (b) => Buffer.from(b).toString('base64url'); const un = (s) => Buffer.from(s, 'base64url');
let T = 1_000_000; const sent = []; let code = 201;
const wp = createWebPush({ now: () => T, post: async (ep, h, body) => { sent.push({ ep, h, body }); return code; } });

// o "navegador": par de chaves + segredo de autenticação
const ua = crypto.createECDH('prime256v1'); const uaPub = ua.generateKeys(); const auth = crypto.randomBytes(16);
const sub = { endpoint: 'https://push.example.test/abc', keys: { p256dh: b64u(uaPub), auth: b64u(auth) } };
assert.strictEqual(wp.add('dk1', { endpoint: 'http://x/y', keys: sub.keys }), 400);            // só https
assert.strictEqual(wp.add('dk1', { endpoint: sub.endpoint, keys: { p256dh: 'AAAA', auth: b64u(auth) } }), 400);
assert.strictEqual(wp.add('dk1', sub), 204); assert.ok(wp.has('dk1') && !wp.has('dkX'));
assert.strictEqual(un(wp.publicKey).length, 65);

// decifra como o navegador faria (RFC 8291)
function decrypt(body) {
  const salt = body.subarray(0, 16); const idlen = body[20]; const asPub = body.subarray(21, 21 + idlen); const ct = body.subarray(21 + idlen);
  const secret = ua.computeSecret(asPub);
  const ikm = Buffer.from(crypto.hkdfSync('sha256', secret, auth, Buffer.concat([Buffer.from('WebPush: info\0'), uaPub, asPub]), 32));
  const cek = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: aes128gcm\0'), 16));
  const nonce = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: nonce\0'), 12));
  const d = crypto.createDecipheriv('aes-128-gcm', cek, nonce); d.setAuthTag(ct.subarray(ct.length - 16));
  const pt = Buffer.concat([d.update(ct.subarray(0, ct.length - 16)), d.final()]);
  assert.strictEqual(pt[pt.length - 1], 2); return pt.subarray(0, pt.length - 1).toString();
}
(async () => {
  assert.strictEqual(await wp.send('dk1', 'int'), 1);
  const m = sent[0]; assert.strictEqual(m.ep, sub.endpoint); assert.deepStrictEqual(JSON.parse(decrypt(m.body)), { k: 'int' });
  assert.strictEqual(m.h.ttl, '1800'); assert.strictEqual(m.h['content-encoding'], 'aes128gcm');
  // VAPID: o JWT é ES256 com a chave pública anunciada, para o "audience" certo
  const [, t, k] = m.h.authorization.match(/^vapid t=([^,]+), k=(.+)$/); assert.strictEqual(k, wp.publicKey);
  const [h, p, s] = t.split('.'); const claims = JSON.parse(un(p).toString()); assert.strictEqual(claims.aud, 'https://push.example.test'); assert.ok(claims.exp > T / 1000);
  const pub = crypto.createPublicKey({ key: Buffer.concat([Buffer.from('3059301306072a8648ce3d020106082a8648ce3d030107034200', 'hex'), un(wp.publicKey)]), format: 'der', type: 'spki' });
  assert.ok(crypto.verify('sha256', Buffer.from(h + '.' + p), { key: pub, dsaEncoding: 'ieee-p1363' }, un(s)));
  // o mesmo aviso do mesmo tipo não repete em 15 s; outro tipo passa; depois dos 15 s, passa de novo
  assert.strictEqual(await wp.send('dk1', 'int'), 0); assert.strictEqual(await wp.send('dk1', 'msg'), 1);
  T += 16_000; assert.strictEqual(await wp.send('dk1', 'int'), 1);
  assert.strictEqual(await wp.send('dkX', 'int'), 0);                                            // sem inscrição, nada
  // inscrição vencida (410) é apagada
  code = 410; T += 16_000; await wp.send('dk1', 'int'); assert.ok(!wp.has('dk1'));
  wp.add('dk2', sub); wp.remove('dk2'); assert.ok(!wp.has('dk2'));
  console.log('webpush: todos os testes passaram');
})().catch((e) => { console.error(e); process.exit(1); });
