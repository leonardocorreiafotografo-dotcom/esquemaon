'use strict';
// Visível só com GPS chegando e interação há menos de 30 min; depois vira ponto invisível; sem GPS some; teto de 2 h; voltar normaliza.
const assert = require('assert');
const { createRadar } = require('./radar.js');
let T = 5_000_000;
const r = createRadar({ now: () => T });
const JPG = 'data:image/jpeg;base64,' + Buffer.from('foto').toString('base64');
const LAT = -27.5954, LNG = -48.548; const mv = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];
const base = { acc: 10, nick: 'Ana', thumb: JPG, adult: true, r: 100 };
const put = (p, n, e, extra = {}) => { const [x, y] = mv(n, e); return r.on(p, { ...base, x, y, ...extra }); };
const [x0, y0] = mv(0, 0); const MIN = 60_000;
const view = (viewer, id) => (r.near(viewer, x0, y0) || []).find((o) => o.id === id);
const person = (v) => !!(v && v.ph === 1 && v.nick);       // aparece com nome e foto
const dot = (v) => !!(v && v.ph === 0 && !v.nick && !v.th); // aparece só como ponto

assert.strictEqual(put('aaaaaaaa', 0, 0), 204); assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia' }), 204);
assert.ok(person(view('aaaaaaaa', 'bbbbbbbb')));
assert.strictEqual(r.background('zzzzzzzz'), 404);
assert.strictEqual(put('cccccccc', 0, 0, { bg: true }), 410);            // segundo plano nunca cria presença nova

// ---- app com GPS rodando na tela apagada (Android): visível até 30 min depois da última interação
assert.strictEqual(r.background('bbbbbbbb'), 204);
for (let i = 1; i <= 29; i++) { T += MIN; assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia', bg: true }), 204); assert.strictEqual(put('aaaaaaaa', 0, 0), 204); }
assert.ok(person(view('aaaaaaaa', 'bbbbbbbb')), 'aos 29 min ainda visível, com nome e foto');
for (let i = 0; i < 3; i++) { T += MIN; put('bbbbbbbb', 40, 0, { nick: 'Bia', bg: true }); put('aaaaaaaa', 0, 0); }
assert.ok(dot(view('aaaaaaaa', 'bbbbbbbb')), 'aos 32 min: vira ponto invisível (sem nome, sem foto)');
assert.ok(!(r.near('bbbbbbbb', x0, y0) || []).some(person), 'e quem está invisível também vê só pontos');
// continua como ponto enquanto o GPS manda posição; no teto de 2 h sai de vez
for (let i = 0; i < 80; i++) { T += MIN; put('bbbbbbbb', 40, 0, { nick: 'Bia', bg: true }); put('aaaaaaaa', 0, 0); }
assert.ok(dot(view('aaaaaaaa', 'bbbbbbbb')), 'aos ~1h55: ainda ponto');
T += 10 * MIN; assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia', bg: true }), 410, 'passou de 2 h: o servidor manda parar');
// voltar ao app (renovar sem bg): volta ao normal na hora
assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia' }), 204);
put('aaaaaaaa', 0, 0); assert.ok(person(view('aaaaaaaa', 'bbbbbbbb')), 'voltou ao app: visível de novo');

// ---- navegador com a tela apagada: sem GPS chegando, segue visível no último lugar por 30 min da última posição enviada, e some
assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia' }), 204); assert.strictEqual(r.background('bbbbbbbb'), 204);
for (let i = 0; i < 29; i++) { T += MIN; put('aaaaaaaa', 0, 0); }
assert.ok(person(view('aaaaaaaa', 'bbbbbbbb')), 'aos 29 min sem GPS: ainda aparece no último lugar');
T += 2 * MIN; put('aaaaaaaa', 0, 0); assert.ok(!view('aaaaaaaa', 'bbbbbbbb'), 'aos 31 min da última posição: some do mapa');
assert.ok(r.entityId('bbbbbbbb') !== undefined && r.count() === 2, 'mas segue ativa para esquema e avisos');
for (let i = 0; i < 100; i++) { T += MIN; put('aaaaaaaa', 0, 0); } r.tick(); assert.strictEqual(r.count(), 1, 'passou de 2 h: sai de vez');
// voltar ao app depois de sumir: normaliza
assert.strictEqual(put('bbbbbbbb', 40, 0, { nick: 'Bia' }), 204); put('aaaaaaaa', 0, 0); assert.ok(person(view('aaaaaaaa', 'bbbbbbbb')), 'voltou ao app: visível de novo');
console.log('segundo plano: todos os testes passaram');
