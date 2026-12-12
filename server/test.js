'use strict';
const http = require('http');
const assert = require('assert');
process.env.PORT = '0';
const { server } = require('./relay.js');

function req(port, method, path, body, headers) {
  return new Promise((ok, no) => {
    const r = http.request({ port, method, path, host: '127.0.0.1', headers: headers || {} }, (res) => { const cs = []; res.on('data', (c) => cs.push(c)); res.on('end', () => { res.body = Buffer.concat(cs); ok(res); }); });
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
  // PWA: serve só a casca (nada de ler outros arquivos do servidor) e o radar local pela internet
  let w = await req(port, 'GET', '/app/'); assert.strictEqual(w.statusCode, 200); assert.ok(w.body.toString().includes('Como você quer estar hoje'));
  w = await req(port, 'GET', '/app/demo.html'); assert.strictEqual(w.statusCode, 200); assert.ok(w.body.toString().includes('DEMONSTRAÇÃO'));
  w = await req(port, 'GET', '/app/manifest.webmanifest'); assert.strictEqual(w.statusCode, 200);
  for (const bad of ['/app/relay.js', '/app/../relay.js', '/app/%2e%2e/relay.js', '/app/places.json']) { w = await req(port, 'GET', bad); assert.strictEqual(w.statusCode, 404, bad); }
  w = await req(port, 'GET', '/app'); assert.strictEqual(w.statusCode, 301);
  const jpg = 'data:image/jpeg;base64,' + Buffer.from('foto').toString('base64');
  const tk = 'r'.repeat(24);
  w = await req(port, 'POST', `/v1/radar/on?p=11111111&t=${tk}`, JSON.stringify({ x: -27.6, y: -48.5, acc: 10, nick: 'Ana', thumb: jpg, adult: true })); assert.strictEqual(w.statusCode, 204);
  w = await req(port, 'POST', `/v1/radar/on?p=11111111&t=${'s'.repeat(24)}`, JSON.stringify({})); assert.strictEqual(w.statusCode, 403);   // outro aparelho não sequestra o apelido
  w = await req(port, 'POST', `/v1/radar/on?p=22222222&t=${tk}`, JSON.stringify({ x: -27.6, y: -48.5, acc: 10, nick: 'Bia', thumb: jpg, adult: false })); assert.strictEqual(w.statusCode, 403);
  w = await req(port, 'POST', `/v1/radar/on?p=22222222&t=${tk}`, JSON.stringify({ x: -27.6, y: -48.5, acc: 10, nick: 'Bia', thumb: jpg, adult: true })); assert.strictEqual(w.statusCode, 204);
  w = await req(port, 'GET', `/v1/radar/near?p=22222222&t=${tk}&x=-27.6&y=-48.5`); const near = JSON.parse(w.body.toString());
  assert.strictEqual(near.length, 1); assert.strictEqual(near[0].nick, 'Ana'); assert.ok(!('lat' in near[0]));
  w = await req(port, 'POST', `/v1/radar/off?p=22222222&t=${tk}`); assert.strictEqual(w.statusCode, 204);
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
  // lugares (as regras finas estão em test-places.js): rotas, formato e nada de identificação
  const tokC = 'c'.repeat(24), tokD = 'd'.repeat(24), id = 'abcdef012345';
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${id}&s=in&x=-27.59&y=-48.55`); assert.strictEqual(r.statusCode, 404);   // lugar ainda não existe
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${id}&s=reg&lat=-27.59&lng=-48.55&n=Bar%20Teste`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'POST', `/v1/here?p=cccccccc&t=${tokC}&id=${id}&s=in&x=-27.5901&y=-48.55&g=1&acc=15`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'POST', `/v1/here?p=dddddddd&t=${tokD}&id=${id}&s=in&x=-27.5899&y=-48.55&g=1&acc=15`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'POST', `/v1/here?p=dddddddd&t=${tokD}&id=${id}&s=in&x=-27.60&y=-48.55`); assert.strictEqual(r.statusCode, 409);  // 1 km: fora do raio
  r = await req(port, 'GET', `/v1/places?lat=-27.6&lng=-48.5&r=30`);
  let lst = JSON.parse(r.body.toString()); const bar = lst.find((x) => x.id === id);
  assert.ok(bar); assert.strictEqual(bar.n, 'Bar Teste'); assert.strictEqual(bar.lvl, 0); assert.ok(!('in' in bar));   // 2 pessoas: sem número
  assert.ok(!JSON.stringify(lst).includes('cccccccc'));
  r = await req(port, 'POST', `/v1/spot?p=cccccccc&t=${tokC}&lat=-27.40&lng=-48.40&x=-27.40&y=-48.40&n=Pra%C3%A7a`); assert.strictEqual(r.statusCode, 200);
  const sid = JSON.parse(r.body.toString()).id; assert.ok(/^[0-9a-f]{12}$/.test(sid));
  r = await req(port, 'POST', `/v1/spot?p=cccccccc&t=${tokC}&lat=-27.40&lng=-48.40&x=-27.40&y=-48.40&n=Xis`); assert.strictEqual(r.statusCode, 409);
  r = await req(port, 'GET', `/v1/wave?id=${id}`); assert.strictEqual(r.statusCode, 200); assert.ok(Array.isArray(JSON.parse(r.body.toString()).w));
  r = await req(port, 'POST', `/v1/claim?p=cccccccc&t=${tokC}&id=${id}&who=Z%C3%A9&c=48999990000`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'GET', `/v1/admin/claims`, null, { 'x-admin-key': 'errada-errada' }); assert.strictEqual(r.statusCode, 403);
  const { places } = require('./relay.js');
  r = await req(port, 'POST', `/v1/report?p=cccccccc&t=${tokC}&w=zzz&dv=abc&why=assedio&id=${id}`); assert.strictEqual(r.statusCode, 204);
  r = await req(port, 'POST', `/v1/report?p=cccccccc&t=${tokC}&w=zzz&why=xx`); assert.strictEqual(r.statusCode, 400);
  const AK = { 'x-admin-key': places.adminKey() };
  r = await req(port, 'GET', `/v1/admin/reports`, null, AK); assert.strictEqual(JSON.parse(r.body.toString())[0].why, 'assedio');
  r = await req(port, 'GET', `/v1/admin/reports`, null, { 'x-admin-key': 'errada' }); assert.strictEqual(r.statusCode, 403);
  r = await req(port, 'GET', `/v1/admin/reports?k=${places.adminKey()}`); assert.strictEqual(r.statusCode, 403);   // chave na URL não vale mais
  r = await req(port, 'GET', `/v1/admin/claims`, null, AK); assert.strictEqual(r.statusCode, 200);
  const cl = JSON.parse(r.body.toString()); assert.strictEqual(cl[0].id, id);
  r = await req(port, 'POST', `/v1/admin/approve?cid=${cl[0].cid}`, null, AK); const ap = JSON.parse(r.body.toString());
  r = await req(port, 'GET', `/v1/gerente/stats?id=${id}`, null, { 'x-manager-key': ap.code }); assert.strictEqual(r.statusCode, 200);
  assert.strictEqual(JSON.parse(r.body.toString()).agora, 1);   // número de verdade (dddddddd foi para 1 km e saiu)
  r = await req(port, 'GET', `/v1/gerente/stats?id=${id}`, null, { 'x-manager-key': 'x' }); assert.strictEqual(r.statusCode, 403);
  r = await req(port, 'GET', `/v1/gerente/stats?id=${id}&k=${encodeURIComponent(ap.code)}`); assert.strictEqual(r.statusCode, 403);   // nem a do gerente
  // galera: o pacote (já cifrado) vai para quem ouve o mesmo canal, e só para quem ouve
  const T1 = '0123456789abcdef', tokE = 'e'.repeat(24), tokF = 'f'.repeat(24), tokG = 'g'.repeat(24);
  const gotE = [], gotF = [], gotG = [];
  const E = await stream(port, `/v1/stream?p=eeeeeeee&t=${tokE}&g=${T1}`, (b) => gotE.push(b));
  const F = await stream(port, `/v1/stream?p=ffffffff&t=${tokF}&g=${T1},zz`, (b) => gotF.push(b));
  const G = await stream(port, `/v1/stream?p=99999999&t=${tokG}`, (b) => gotG.push(b));
  await wait(100);
  const gp = Buffer.from('pacote-da-galera-cifrado');
  r = await req(port, 'POST', `/v1/crew?g=${T1}&p=eeeeeeee&t=${tokE}`, gp); assert.strictEqual(r.statusCode, 204); assert.strictEqual(r.headers['x-delivered'], '1');
  await wait(100);
  assert.strictEqual(gotF.length, 1); assert.ok(gotF[0].equals(gp)); assert.strictEqual(gotE.length, 0); assert.strictEqual(gotG.length, 0);
  r = await req(port, 'POST', `/v1/crew?g=${T1}&p=99999999&t=${tokG}`, gp); assert.strictEqual(r.statusCode, 403);       // não ouve o canal
  r = await req(port, 'POST', `/v1/crew?g=XYZ&p=eeeeeeee&t=${tokE}`, gp); assert.strictEqual(r.statusCode, 400);
  F.close(); await wait(100);
  const { topics } = require('./relay.js'); assert.deepStrictEqual([...topics.get(T1)], ['eeeeeeee']);           // quem saiu deixa o canal
  E.close(); G.close(); await wait(100); assert.ok(!topics.has(T1));
  // radar por GPS: 9 células + lugar + galeras cabem (até 16 canais) e /v1/topic entrega para quem ouve a mesma célula
  const cells = Array.from({ length: 14 }, (_, i) => i.toString(16).padStart(16, 'a'));
  const gotH = [], gotI = [];
  const H = await stream(port, `/v1/stream?p=33333333&t=${'h'.repeat(24)}&g=${cells.join(',')}`, (b) => gotH.push(b));
  const I = await stream(port, `/v1/stream?p=44444444&t=${'i'.repeat(24)}&g=${cells[13]}`, (b) => gotI.push(b));
  await wait(100);
  r = await req(port, 'POST', `/v1/topic?g=${cells[13]}&p=33333333&t=${'h'.repeat(24)}`, gp); assert.strictEqual(r.statusCode, 204); assert.strictEqual(r.headers['x-delivered'], '1');
  await wait(100); assert.strictEqual(gotI.length, 1); assert.strictEqual(gotH.length, 0);
  H.close(); I.close(); await wait(50);
  // x-forwarded-for só vale vindo do proxy local: aqui o teste é local, então conta (a regra completa está em clientIp)
  r = await req(port, 'GET', `/v1/admin`); assert.ok(r.body.toString().includes('Administração'));
  r = await req(port, 'GET', `/v1/gerente`); assert.ok(r.body.toString().includes('Painel do lugar'));
  // limite de ritmo
  let last = 0;
  for (let i = 0; i < 70; i++) { r = await req(port, 'POST', `/v1/send?to=aaaaaaaa&p=bbbbbbbb&t=${tokB}`, pkt); last = r.statusCode; }
  assert.strictEqual(last, 429);
  console.log('servidor: todos os testes passaram');
  A2.close(); B.close(); server.close(); process.exit(0);
});
