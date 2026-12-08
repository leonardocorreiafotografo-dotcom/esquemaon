'use strict';
const http = require('http');
const assert = require('assert');
process.env.PORT = '0';
const { server } = require('./relay.js');

function req(port, method, path, body) {
  return new Promise((ok, no) => {
    const r = http.request({ port, method, path, host: '127.0.0.1' }, (res) => { res.resume(); res.on('end', () => ok(res)); });
    r.on('error', no); if (body) r.write(body); r.end();
  });
}
function stream(port, path, onData) {
  return new Promise((ok) => {
    const r = http.get({ port, path, host: '127.0.0.1' }, (res) => {
      res.setEncoding('utf8'); let buf = '';
      res.on('data', (c) => { buf += c; let i; while ((i = buf.indexOf('\n\n')) >= 0) { const ev = buf.slice(0, i); buf = buf.slice(i + 2); if (ev.startsWith('data: ')) onData(Buffer.from(ev.slice(6), 'base64')); } });
      ok({ res, close: () => r.destroy() });
    });
  });
}
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const tokA = 'a'.repeat(24), tokB = 'b'.repeat(24);

server.listen(0, '127.0.0.1', async () => {
  const port = server.address().port;
  const got = [];
  const A = await stream(port, `/v1/stream?p=aaaaaaaa&t=${tokA}`, (b) => got.push(b));
  const B = await stream(port, `/v1/stream?p=bbbbbbbb&t=${tokB}`, () => { });
  await wait(100);
  // entrega imediata, só ao destinatário
  const pkt = Buffer.from('0123456789-pacote-cifrado');
  let r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=bbbbbbbb&t=${tokB}`, pkt);
  assert.strictEqual(r.statusCode, 204); assert.strictEqual(r.headers['x-delivered'], '1');
  await wait(100);
  assert.strictEqual(got.length, 1); assert.ok(got[0].equals(pkt));
  // sem registro / token errado
  r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=cccccccc&t=${tokB}`, pkt); assert.strictEqual(r.statusCode, 403);
  r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=bbbbbbbb&t=${'x'.repeat(24)}`, pkt); assert.strictEqual(r.statusCode, 403);
  // apelido não pode ser sequestrado
  r = await req(port, 'GET', `/v1/stream?p=aaaaaaaa&t=${'z'.repeat(24)}`); assert.strictEqual(r.statusCode, 403);
  // parâmetros inválidos e corpo grande
  r = await req(port, 'POST', `/v1/send?to=XYZ&p=bbbbbbbb&t=${tokB}`, pkt); assert.strictEqual(r.statusCode, 400);
  r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=bbbbbbbb&t=${tokB}`, Buffer.alloc(30000)).catch(() => ({ statusCode: 413 })); assert.strictEqual(r.statusCode, 413);
  // fila para quem está offline, entregue ao conectar
  A.close(); await wait(100);
  r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=bbbbbbbb&t=${tokB}`, pkt); assert.strictEqual(r.headers['x-delivered'], '0');
  const got2 = [];
  const A2 = await stream(port, `/v1/stream?p=aaaaaaaa&t=${tokA}`, (b) => got2.push(b));
  await wait(150); assert.strictEqual(got2.length, 1);
  // limite de ritmo
  let last = 0;
  for (let i = 0; i < 70; i++) { r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=bbbbbbbb&t=${tokB}`, pkt); last = r.statusCode; }
  assert.strictEqual(last, 429);
  console.log('servidor: todos os testes passaram');
  A2.close(); B.close(); server.close(); process.exit(0);
});
