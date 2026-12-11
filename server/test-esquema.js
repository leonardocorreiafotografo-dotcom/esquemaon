'use strict';
const assert = require('assert');
const { createRadar } = require('./radar.js');
const { createEsquema, MAX_LIKES } = require('./esquema.js');

let T = 5_000_000;
const sent = [];
const esq = createEsquema({ now: () => T, notify: (to, o) => sent.push({ to, ...o }) });
const r = createRadar({ now: () => T, rel: esq });
const JPG = 'data:image/jpeg;base64,' + Buffer.from('foto').toString('base64');
const LAT = -27.5954, LNG = -48.548;
const mv = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];
const put = (p, n, e, sg) => { const [x, y] = mv(n, e); return r.on(p, { x, y, acc: 10, nick: p.slice(0, 3), thumb: JPG, adult: true, r: 100, sg }); };
const near = (p, n = 0, e = 0) => r.near(p, ...mv(n, e));
const ids = (l) => l.map((o) => o.id).sort();

const LEO = { w: 'h', a: 35, tp: ['cv'], sk: ['m'], rc: 'camisa azul' };
const CAMILA = { w: 'm', a: 27, tp: ['cv', 'dc'], sk: ['h'], rc: 'vestido vermelho' };
const BIA = { w: 'm', a: 24, tp: ['dc'], sk: ['m'] };                  // só quer conhecer mulheres: não combina com Leo
const CASAL = { w: 'c', a: 34, tp: ['cs'], sk: ['c', 'm'] };

// perfil inválido
assert.strictEqual(put('aaaaaaaa', 0, 0, { w: 'x', a: 30, sk: ['m'] }), 400);
assert.strictEqual(put('aaaaaaaa', 0, 0, { w: 'h', a: 17, sk: ['m'] }), 400);
assert.strictEqual(put('aaaaaaaa', 0, 0, { w: 'h', a: 30, sk: [] }), 400);

assert.strictEqual(put('1eo00000', 0, 0, LEO), 204);
assert.strictEqual(put('ca000000', 20, 15, CAMILA), 204);
assert.strictEqual(put('b1a00000', -20, 10, BIA), 204);
assert.strictEqual(put('cc000000', 10, -30, CASAL), 204);
assert.strictEqual(r.on('d0000000', { x: mv(5, 5)[0], y: mv(5, 5)[1], acc: 10, nick: 'App', thumb: JPG, adult: true, r: 100 }), 204);   // app antigo, sem perfil

// 1) só aparece quem combina dos dois lados, com o perfil; quem não tem perfil não aparece para quem tem
assert.deepStrictEqual(ids(near('1eo00000')), ['ca000000']);
const c = near('1eo00000')[0];
assert.strictEqual(c.w, 'm'); assert.strictEqual(c.a, 27); assert.deepStrictEqual(c.tp, ['cv', 'dc']); assert.strictEqual(c.rc, undefined);   // como reconhecer: só depois do esquema
assert.ok(!c.m);
assert.deepStrictEqual(ids(near('b1a00000', -20, 10)), []);             // Bia não vê Leo nem Camila
assert.ok(!near('d0000000', 5, 5).some((o) => o.id === '1eo00000'));    // app antigo não vê quem usa o sinal

// 2) interesse em segredo: não avisa ninguém
assert.deepStrictEqual(esq.like('1eo00000', 'ca000000', r.sees('1eo00000', 'ca000000')), { code: 200, match: false });
assert.strictEqual(sent.length, 0);
assert.deepStrictEqual(esq.mine('ca000000'), { likes: [], matches: [] });   // Camila não fica sabendo
// não dá para marcar quem não combina
assert.strictEqual(esq.like('1eo00000', 'b1a00000', r.sees('1eo00000', 'b1a00000')).code, 400);

// 3) ponto borrado antes do esquema
const real = { e: 15, n: 20 };
let blur = 0; for (let i = 0; i < 10; i++) { T += 5_000; put('1eo00000', 0, 0, LEO); put('ca000000', 20, 15, CAMILA); const o = near('1eo00000')[0]; blur = Math.max(blur, Math.hypot(o.e - real.e, o.n - real.n)); }
assert.ok(blur > 1, 'antes do esquema precisa ser aproximado');

// 4) dos dois: deu esquema, os dois são avisados, e o ponto fica exato só entre os dois
assert.deepStrictEqual(esq.like('ca000000', '1eo00000', r.sees('ca000000', '1eo00000')), { code: 200, match: true });
assert.deepStrictEqual(sent.map((m) => m.to + ':' + m.k + ':' + m.id).sort(), ['1eo00000:esq:ca000000', 'ca000000:esq:1eo00000']);
const ex = near('1eo00000')[0];
assert.strictEqual(ex.m, 1); assert.strictEqual(ex.rc, 'vestido vermelho'); assert.ok(Math.hypot(ex.e - real.e, ex.n - real.n) < 0.5, 'exato depois do esquema');
assert.deepStrictEqual(esq.mine('1eo00000'), { likes: ['ca000000'], matches: ['ca000000'] });
// outro homem continua vendo a Camila no ponto aproximado
assert.strictEqual(put('a0000000', 10, -30, { w: 'h', a: 40, tp: ['cv'], sk: ['m'] }), 204);
const cc = near('a0000000', 10, -30).find((o) => o.id === 'ca000000'); assert.ok(cc && !cc.m);
assert.ok(!near('cc000000', 10, -30).some((o) => o.id === 'ca000000'));   // casal que busca casal ou mulher, e ela só homem: não se veem

// 5) recados só entre quem deu esquema
sent.length = 0;
assert.strictEqual(esq.act('1eo00000', 'ca000000', 'going'), 204);
assert.deepStrictEqual(sent, [{ to: 'ca000000', k: 'act', id: '1eo00000', a: 'going' }]);
assert.strictEqual(esq.act('1eo00000', 'cc000000', 'going'), 403);
assert.strictEqual(esq.act('1eo00000', 'ca000000', 'xss'), 400);

// 6) desistir: acaba o esquema, avisa o outro, volta o ponto aproximado
sent.length = 0;
assert.strictEqual(esq.act('ca000000', '1eo00000', 'bye'), 204);
assert.deepStrictEqual(sent, [{ to: '1eo00000', k: 'fim', id: 'ca000000' }]);
assert.ok(!near('1eo00000')[0].m);

// 7) bloquear: um some para o outro e não dá mais para marcar
assert.strictEqual(esq.block('ca000000', '1eo00000'), 204);
assert.deepStrictEqual(ids(near('1eo00000')), []);
assert.ok(!near('ca000000', 20, 15).some((o) => o.id === '1eo00000'));
assert.strictEqual(esq.like('1eo00000', 'ca000000', true).code, 409);

// 8) limite de interesses por noite
for (let i = 0; i < MAX_LIKES; i++) esq.like('f0000000', (0x10000000 + i).toString(16), true);
assert.strictEqual(esq.like('f0000000', 'ffffffff', true).code, 429);
T += 13 * 3600_000; esq.tick();
assert.strictEqual(esq.like('f0000000', 'ffffffff', true).code, 200);     // noite nova

// 9) tudo some com o tempo
assert.deepStrictEqual(esq.mine('1eo00000'), { likes: [], matches: [] });

console.log('esquema: todos os testes passaram');
