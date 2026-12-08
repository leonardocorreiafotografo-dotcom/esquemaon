'use strict';
const http = require('http');
const assert = require('assert');
process.env.PORT = '0';
const { server } = require('./relay.js');

function req(port, method, path, body) {
  return new Promise((ok, no) => {
    const r = http.request({ port, method, path, host: '127.0.0.1' }, (res) => { const cs = []; res.on('data', (c) => cs.push(c)); res.on('end', () => { res.body = Buffer.concat(cs); ok(res); }); });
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
  // lugares: registro, presença anônima e contagem
  const tokC = 'c'.repeat(24), tokD = 'd'.repeat(24), id = 'abcdef012345';
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${id}&s=in`); assert.strictEqual(r.statusCode, 404);   // lugar ainda não existe
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${id}&s=reg&lat=-27.59&lng=-48.55&n=Bar%20Teste`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${id}&s=in`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'POST', `/v1/here?p=dddddddd&t=${tokD}&id=${id}&s=going`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'GET', `/v1/places?lat=-27.6&lng=-48.5&r=30`);
  let lst = JSON.parse(r.body.toString()); assert.strictEqual(lst.length, 1);
  assert.strictEqual(lst[0].in, 1); assert.strictEqual(lst[0].go, 1); assert.strictEqual(lst[0].n, 'Bar Teste');
  assert.ok(!JSON.stringify(lst).includes('cccccccc'));                      // nenhuma identificação sai
  r = await req(port, 'POST', `/v1/here?p=dddddddd&t=${tokD}&id=${id}&s=in`);   // quem ia agora chegou
  lst = JSON.parse((await req(port, 'GET', `/v1/places?lat=-27.6&lng=-48.5`)).body.toString()); assert.strictEqual(lst[0].in, 2); assert.strictEqual(lst[0].go, 0);
  r = await req(port, 'POST', `/v1/here?p=dddddddd&t=${tokD}&id=${id}&s=out`);
  lst = JSON.parse((await req(port, 'GET', `/v1/places?lat=-27.6&lng=-48.5`)).body.toString()); assert.strictEqual(lst[0].in, 1);
  lst = JSON.parse((await req(port, 'GET', `/v1/places?lat=10&lng=10&r=30`)).body.toString()); assert.strictEqual(lst.length, 0);   // longe
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${id}&s=reg&lat=999&lng=0&n=x`); assert.strictEqual(r.statusCode, 400);
  // ponto da comunidade: só aparece com 2+ pessoas, id precisa bater com a célula
  const cid = require('crypto').createHash('sha256').update('EOCELL|-27.500|-48.400').digest('hex').slice(0, 12);
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${cid}&s=going&la=-27.500&lo=-48.400`); assert.strictEqual(r.statusCode, 204);
  lst = JSON.parse((await req(port, 'GET', `/v1/places?lat=-27.5&lng=-48.4`)).body.toString()); assert.ok(!lst.some((x) => x.id === cid));   // 1 pessoa: invisível
  r = await req(port, 'POST', `/v1/here?p=dddddddd&t=${tokD}&id=${cid}&s=in&la=-27.500&lo=-48.400`); assert.strictEqual(r.statusCode, 204);
  lst = JSON.parse((await req(port, 'GET', `/v1/places?lat=-27.5&lng=-48.4`)).body.toString());
  const cp = lst.find((x) => x.id === cid); assert.ok(cp); assert.strictEqual(cp.in, 1); assert.strictEqual(cp.go, 1);
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=aaaaaaaaaaaa&s=going&la=-27.500&lo=-48.400`); assert.strictEqual(r.statusCode, 400);  // id falso
  console.log('hash-js', cid);
  // limite de ritmo
  let last = 0;
  for (let i = 0; i < 70; i++) { r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=bbbbbbbb&t=${tokB}`, pkt); last = r.statusCode; }
  assert.strictEqual(last, 429);
  console.log('servidor: todos os testes passaram');
  A2.close(); B.close(); server.close(); process.exit(0);
});
