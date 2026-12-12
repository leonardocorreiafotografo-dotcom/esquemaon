'use strict';
// Tela apagada / segundo plano: visível por pouco tempo, ativa até 30 min, depois sai; voltar ao app normaliza.
const assert = require('assert');
const { createRadar } = require('./radar.js');
let T = 5_000_000;
const r = createRadar({ now: () => T });
const JPG = 'data:image/jpeg;base64,' + Buffer.from('foto').toString('base64');
const LAT = -27.5954, LNG = -48.548; const mv = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];
const base = { acc: 10, nick: 'Ana', thumb: JPG, adult: true, r: 100 };
const put = (p, n, e, extra = {}) => { const [x, y] = mv(n, e); return r.on(p, { ...base, x, y, ...extra }); };
const [x0, y0] = mv(0, 0); const MIN = 60_000;
const sees = (viewer, id) => !!(r.near(viewer, x0, y0) || []).some((o) => o.id === id);

assert.strictEqual(put('aaaaaaaa', 0, 0), 204); assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia' }), 204);
assert.ok(sees('aaaaaaaa', 'bbbbbbbb'));
assert.strictEqual(r.background('zzzzzzzz'), 404);                       // quem não está no radar não entra em segundo plano
assert.strictEqual(put('cccccccc', 0, 0, { bg: true }), 410);            // segundo plano nunca cria presença nova

// B apaga a tela: o app dela(e) para de renovar. Continua visível no último lugar por até 10 min, então some
assert.strictEqual(r.background('bbbbbbbb'), 204);
T += 5 * MIN; assert.strictEqual(put('aaaaaaaa', 0, 0), 204);              // A segue com o app aberto
assert.ok(sees('aaaaaaaa', 'bbbbbbbb'), 'ainda visível aos 5 min');
T += 6 * MIN; assert.strictEqual(put('aaaaaaaa', 0, 0), 204);
assert.ok(!sees('aaaaaaaa', 'bbbbbbbb'), 'não visível aos 11 min');
assert.ok(r.entityId('bbbbbbbb') !== undefined && r.count() === 2, 'mas ainda ativa (esquema, avisos) até 30 min');
// quem está em segundo plano e some do radar também não vê ninguém
T += 20 * MIN; r.tick(); assert.strictEqual(r.count() <= 1, true, 'aos 31 min sai de vez');
assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia', bg: true }), 410);

// app nativo em segundo plano renovando a posição: a visibilidade ainda acaba aos 10 min (a posição continua atualizando)
assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia' }), 204);
assert.strictEqual(r.background('bbbbbbbb'), 204);
for (let i = 0; i < 8; i++) { T += MIN; assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia', bg: true }), 204); assert.strictEqual(put('aaaaaaaa', 0, 0), 204); }
// ... visível aos 8 min, invisível depois dos 10
const T0 = T;
assert.ok(sees('aaaaaaaa', 'bbbbbbbb'), 'visível aos 8 min em segundo plano');
for (let i = 0; i < 3; i++) { T += MIN; put('bbbbbbbb', 40, 0, { nick: 'Bia', bg: true }); put('aaaaaaaa', 0, 0); }
assert.ok(!sees('aaaaaaaa', 'bbbbbbbb'), 'invisível aos 11 min mesmo renovando');
// voltou ao app (renovou sem bg): volta ao normal
assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia' }), 204);
assert.ok(sees('aaaaaaaa', 'bbbbbbbb'), 'voltou ao app: visível de novo');
console.log('segundo plano: todos os testes passaram');
