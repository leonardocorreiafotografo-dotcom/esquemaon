'use strict';
const assert = require('assert');
const { createRadar } = require('./radar.js');
let T = 1_000_000;
const r = createRadar({ now: () => T });
const JPG = 'data:image/jpeg;base64,' + Buffer.from('foto').toString('base64');
const LAT = -27.5954, LNG = -48.548;
const mv = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];
const base = { acc: 10, nick: 'Ana', thumb: JPG, adult: true, r: 100 };
const put = (p, n, e, extra = {}) => { const [x, y] = mv(n, e); return r.on(p, { ...base, x, y, ...extra }); };
const dist = (a) => Math.hypot(a.e, a.n);

// validações
assert.strictEqual(put('aaaaaaaa', 0, 0, { acc: 90 }), 422);
assert.strictEqual(put('aaaaaaaa', 0, 0, { adult: false }), 403);
assert.strictEqual(put('aaaaaaaa', 0, 0, { nick: '  ' }), 400);
assert.strictEqual(put('aaaaaaaa', 0, 0, { thumb: 'data:text/html;base64,AAAA' }), 400);
assert.strictEqual(put('aaaaaaaa', 0, 0, { thumb: 'data:image/jpeg;base64,' + 'A'.repeat(17000) }), 400);
assert.strictEqual(r.count(), 0);

// 100 m: quem está ON vê nome e foto de quem está perto, nunca de quem está longe
assert.strictEqual(put('aaaaaaaa', 0, 0), 204);                 // eu (ana)
assert.strictEqual(put('bbbbbbbb', 60, 0, { nick: 'Bia' }), 204);
assert.strictEqual(put('cccccccc', 0, 150, { nick: 'Cris' }), 204);   // a 150 m: fora do radar
const [x0, y0] = mv(0, 0);
let l = r.near('aaaaaaaa', x0, y0);
assert.strictEqual(l.length, 1); assert.strictEqual(l[0].id, 'bbbbbbbb'); assert.strictEqual(l[0].nick, 'Bia'); assert.ok(l[0].th.startsWith('data:image/jpeg'));

// posição borrada: nunca o ponto exato, no máximo ~70 m do real, e anda de 5 em 5 s
const real = { e: 0, n: 60 }; const seen = new Set(); let max = 0, same = 0;
for (let i = 0; i < 40; i++) {
  T += 5_000; const o = r.near('aaaaaaaa', x0, y0)[0];
  seen.add(o.e + ',' + o.n); max = Math.max(max, Math.hypot(o.e - real.e, o.n - real.n));
  if (o.e === real.e && o.n === real.n) same++;
  put('aaaaaaaa', 0, 0); put('bbbbbbbb', 60, 0, { nick: 'Bia' });      // renovam
}
assert.ok(max <= 35 * Math.SQRT2 + 20 + 1, 'passou do limite: ' + max); assert.ok(seen.size > 30); assert.strictEqual(same, 0);
// na mesma janela de 5 s, o ponto é o mesmo para quem olha de dois lugares
const a1 = r.near('aaaaaaaa', x0, y0)[0]; const a2 = r.near('aaaaaaaa', x0, y0)[0]; assert.deepStrictEqual(a1, a2);
// a resposta nunca carrega a posição real (lat/lng)
assert.ok(!('lat' in a1) && !('lng' in a1));

// quem não está ON vê só pontos: sem nome e sem foto
const [x1, y1] = mv(10, 10);
const anon = r.near('dddddddd', x1, y1);
assert.ok(anon.length >= 1 && anon.every((o) => o.nick === undefined && o.th === undefined));

// privado dentro de um lugar: só quem está no mesmo lugar vê; público aparece para fora, marcado como "dentro"
const PL = '0123456789ab', PL2 = 'ba9876543210';
assert.strictEqual(put('eeeeeeee', 30, 30, { nick: 'Edu', pl: PL, pub: false }), 204);
assert.ok(!r.near('aaaaaaaa', x0, y0).some((o) => o.id === 'eeeeeeee'));                    // ana, de fora, não vê
assert.strictEqual(put('ffffffff', 20, 20, { nick: 'Fê', pl: PL }), 204);                   // dentro do mesmo lugar
assert.ok(r.near('ffffffff', ...mv(20, 20)).some((o) => o.id === 'eeeeeeee' && o.in === 1)); // fê vê o privado
assert.strictEqual(put('gggggggg', 25, 25, { nick: 'Gil', pl: PL2 }), 204);                 // dentro de OUTRO lugar
assert.ok(!r.near('gggggggg', ...mv(25, 25)).some((o) => o.id === 'eeeeeeee'));
assert.strictEqual(put('hhhhhhhh', 5, 5, { nick: 'Hal', pl: PL, pub: true }), 204);        // público dentro: ana vê, marcado "dentro"
assert.ok(r.near('aaaaaaaa', x0, y0).some((o) => o.id === 'hhhhhhhh' && o.in === 1));
assert.strictEqual(put('iiiiiiii', 5, 5, { pl: 'xyz' }), 400);
['eeeeeeee', 'ffffffff', 'gggggggg', 'hhhhhhhh'].forEach((x) => r.off(x));

// ponto x visível, e alcance de 50 m: quem vê é visto
T += 10_000;
assert.strictEqual(put('jjjjjjjj', 20, 0, { nick: 'Jo', vis: false, thumb: '' }), 204);           // Jo é só ponto
assert.strictEqual(put('aaaaaaaa', 0, 0), 204);
let lj = r.near('aaaaaaaa', x0, y0).find((o) => o.id === 'jjjjjjjj');
assert.ok(lj && lj.ph === 0 && lj.nick === undefined && lj.th === undefined);                    // ana (visível) vê Jo só como ponto
assert.strictEqual(put('jjjjjjjj', 20, 0, { nick: 'Jo', vis: false, thumb: JPG }), 400);          // ponto não manda foto
assert.strictEqual(put('kkkkkkkk', 25, 0, { nick: 'Kau' }), 204);
const lk = r.near('aaaaaaaa', x0, y0).find((o) => o.id === 'kkkkkkkk'); assert.ok(lk.ph === 1 && lk.nick === 'Kau' && lk.th);
// Jo (ponto) olhando: vê todo mundo só como ponto
const lJo = r.near('jjjjjjjj', ...mv(20, 0)); assert.ok(lJo.length >= 2 && lJo.every((o) => o.ph === 0 && o.nick === undefined && o.th === undefined));
// alcance: Léa a 80 m com r=50 não aparece nem para Ana (r=100); com r=100 aparece
assert.strictEqual(put('llllllll', 80, 0, { nick: 'Léa', r: 50 }), 204);
assert.ok(!r.near('aaaaaaaa', x0, y0).some((o) => o.id === 'llllllll'));
assert.strictEqual(put('llllllll', 80, 0, { nick: 'Léa', r: 100 }), 204);
assert.ok(r.near('aaaaaaaa', x0, y0).some((o) => o.id === 'llllllll'));
['jjjjjjjj', 'kkkkkkkk', 'llllllll'].forEach((x) => r.off(x));

// alcance de 25 m: quem escolhe 25 m só enxerga (e só é visto) até 25 m
assert.strictEqual(put('aaaaaaaa', 0, 0, { r: 25 }), 204);
assert.strictEqual(put('mmmmmmmm', 40, 0, { nick: 'Mia', r: 100 }), 204);
assert.ok(!r.near('aaaaaaaa', x0, y0).some((o) => o.id === 'mmmmmmmm'));
assert.strictEqual(put('mmmmmmmm', 20, 0, { nick: 'Mia', r: 100 }), 204);
assert.ok(r.near('aaaaaaaa', x0, y0).some((o) => o.id === 'mmmmmmmm'));
r.off('mmmmmmmm'); put('aaaaaaaa', 0, 0);

// sair e expirar
r.off('bbbbbbbb'); assert.strictEqual(r.near('aaaaaaaa', x0, y0).length, 0);
put('bbbbbbbb', 60, 0); T += 3 * 60_000 + 1; r.tick(); assert.strictEqual(r.count(), 0);
// "vou pra lá": quem disse que vai para um lugar aparece marcado como indo (go=1), sem dizer para onde
{
  const goes = new Set(['g2000000']);
  const r2 = createRadar({ now: () => T, goingOf: (p) => (goes.has(p) ? 'abcdef012345' : null) });
  const [ax, ay] = mv(0, 0), [bx, by] = mv(30, 0), [cx, cy] = mv(-30, 0);
  r2.on('g1000000', { ...base, x: ax, y: ay, vis: false, thumb: '', nick: 'x' });
  r2.on('g2000000', { ...base, x: bx, y: by, vis: false, thumb: '', nick: 'x' });
  r2.on('g3000000', { ...base, x: cx, y: cy, vis: false, thumb: '', nick: 'x' });
  const l = r2.near('g1000000', ax, ay);
  assert.strictEqual(l.find((o) => o.id === 'g2000000').go, 1);
  assert.strictEqual(l.find((o) => o.id === 'g3000000').go, undefined);
  assert.ok(!JSON.stringify(l).includes('abcdef012345'));
}
console.log('radar: todos os testes passaram');
