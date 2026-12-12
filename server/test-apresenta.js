'use strict';
const assert = require('assert');
const { createRadar } = require('./radar.js');
const { createEsquema } = require('./esquema.js');
const { createGrupos } = require('./grupos.js');
const { createApresenta } = require('./apresenta.js');
const { rude } = require('./words.js');

let T = 20_000_000_000;
const sent = [];
const notify = (to, o) => sent.push({ to, ...o });
let radar = null;
const esq = createEsquema({ now: () => T, notify, groups: { entityId: (p) => radar.entityId(p), members: (e) => radar.members(e) }, needs: (e) => radar.hasWoman(e) });
const gr = createGrupos({ now: () => T, notify, dayThumb: (p) => radar.dayThumb(p) });
radar = createRadar({ now: () => T, rel: esq, grupos: gr });
const ap = createApresenta({ now: () => T, notify, esquema: esq, radar, grupos: gr, rude });

const mkjpg = (s) => 'data:image/jpeg;base64,' + Buffer.from(s).toString('base64');
const LAT = -27.5954, LNG = -48.548;
const mv = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];
const put = (p, n, e, sg, nick) => { const [x, y] = mv(n, e); return radar.on(p, { x, y, acc: 10, nick: nick || p.slice(0, 3), thumb: mkjpg('foto-' + p), adult: true, r: 100, sg }); };
const near = (p, n = 0, e = 0, f) => radar.near(p, ...mv(n, e), f);
const A = 'aa000001', B = 'bb000002', C = 'cc000003', Tt = 'dd000004', N = 'ee000005', M = 'ff000006';
const ESQ = { w: 'e', a: 35 };
const ELA = { w: 'm', a: 27, tp: ['cv'], sk: ['h'] };                   // amiga: procura homens
const ELE = { w: 'h', a: 30, tp: ['cv'], sk: ['m'], rc: 'camisa azul' };  // o estranho: procura mulheres
const MULHER2 = { w: 'm', a: 25, tp: ['cv'], sk: ['m'] };                 // procura mulheres: não combina com a amiga B

// perfil Esquematizar: só idade; sem ela, não vale
assert.strictEqual(put(A, 0, 0, { w: 'e', a: 17 }), 400);
assert.strictEqual(put(A, 0, 0, ESQ, 'Ana'), 204);
assert.strictEqual(put(B, 10, 0, ELA, 'Bia'), 204);
assert.strictEqual(put(Tt, 20, 10, ELE, 'Tom'), 204);
assert.strictEqual(put(M, 30, 0, MULHER2, 'Mel'), 204);
assert.strictEqual(put(N, 5, 5, ELE, 'Nando'), 204);

// ---- quem é Esquematizadora aparece no radar (regras de visualização normais), com a marca, mas NÃO pode ser chamada
for (const p of [B, Tt, M, N]) {
  const o = near(p, 10, 0).find((x) => x.id === A);
  assert.ok(o && o.ex === 1 && o.th && o.ph === 1, 'esquematizadora visível para ' + p);
  for (const k of ['nick', 'w', 'a', 'tp', 'sk', 'rc', 'm']) assert.ok(!(k in o), 'sem ' + k);     // só a foto pequena e a marca
  assert.ok(!radar.sees(p, A), 'não é candidata');
  assert.strictEqual(esq.like(p, A, radar.sees(p, A), 10).code, 400);                                  // não dá para chamar
}
assert.ok(!near(N, 300, 0).some((x) => x.id === A), 'fora do alcance, some como qualquer pessoa');
assert.strictEqual(esq.block(M, A), 204); assert.ok(!near(M, 10, 0).some((x) => x.id === A), 'bloqueio vale');   // bloquear some com ela
assert.deepStrictEqual(near(A), []);                                      // sem escolher um amigo, não vê ninguém

// ---- amizade = grupo em comum
const g = gr.create(B, { n: 'Amigas da Vila', pn: 'Bar', lat: mv(0, 0)[0], lng: mv(0, 0)[1], at: T + 3600_000, ap: 'open', nick: 'Bia' });
assert.deepStrictEqual(near(A, 0, 0, B), []);                              // ainda não são amigos: nada
assert.strictEqual(gr.join(A, 'Ana', g.k).st, 'in');
assert.deepStrictEqual(gr.matesOf(A), [{ id: B, nick: 'Bia' }]);
assert.ok(gr.mates(A, B) && !gr.mates(A, Tt));

// ---- o que o Esquematizar vê: só fotos pequenas de quem combina com o AMIGO escolhido
const seen = near(A, 0, 0, B);
assert.deepStrictEqual(seen.map((o) => o.id).sort(), [N, Tt].sort());     // Tom e Nando combinam com Bia; Mel não
for (const o of seen) { assert.ok(o.th && o.ph === 1); for (const k of ['nick', 'w', 'a', 'tp', 'sk', 'rc', 'mb', 'cr', 'm']) assert.ok(!(k in o), 'sem ' + k); }
assert.deepStrictEqual(near(A, 0, 0, Tt), []);                             // Tom não é amigo dele (não está em grupo com A)

// ---- criar o pedido
const ph = 'Minha amiga quer ficar com você';
assert.strictEqual(ap.create(A, { for: Tt, to: N, t: ph }).code, 403);    // só amigos
assert.strictEqual(ap.create(A, { for: B, to: Tt, t: 'oi' }).code, 400);   // frase curta
assert.strictEqual(ap.create(A, { for: B, to: Tt, t: 'seu cu' }).code, 400);   // frase imprópria
assert.strictEqual(ap.create(A, { for: B, to: M, t: ph }).code, 404);     // Mel não combina com a Bia
assert.strictEqual(ap.create(A, { for: B, to: A, t: ph }).code, 400);
sent.length = 0;
const r1 = ap.create(A, { for: B, to: Tt, t: ph }); assert.strictEqual(r1.code, 200);
assert.deepStrictEqual(sent, [{ to: B, k: 'apr', id: A, r: r1.id }]);     // só a amiga é avisada
assert.strictEqual(ap.create(A, { for: B, to: Tt, t: ph }).code, 409);    // não repete
// a amiga vê o pedido: foto pequena do estranho e a frase; sem nome nem dados
const inc = ap.mine(B).inc[0];
assert.ok(inc.th.length === 1 && inc.t === ph && inc.nick === 'Ana' && inc.to === Tt && !('a' in inc) && !('w' in inc));
// nada chegou ao estranho antes de a amiga autorizar
assert.deepStrictEqual(esq.mine(Tt).inc, []); assert.ok(!sent.some((m) => m.to === Tt));
assert.deepStrictEqual(ap.mine(A).out.map((x) => x.st), ['wait']);
assert.strictEqual(ap.decide(A, r1.id, true).code, 403);                  // só a amiga decide
assert.strictEqual(ap.decide(Tt, r1.id, true).code, 403);
assert.strictEqual(esq.like(A, Tt, radar.sees(A, Tt), 10).code, 400);      // e o Esquematizar não consegue "dar esquema" por si
// ---- a amiga autoriza: chega ao estranho como "apresentado por", com a frase
sent.length = 0;
const d1 = ap.decide(B, r1.id, true); assert.strictEqual(d1.code, 200); assert.strictEqual(d1.match, false);
assert.deepStrictEqual(sent.map((m) => m.to + ':' + m.k).sort(), [A + ':aprok', Tt + ':int']);
assert.deepStrictEqual(sent.find((m) => m.to === Tt), { to: Tt, k: 'int', id: B, s: 600, v: { n: 'Ana', t: ph, a: A } });
assert.deepStrictEqual(esq.mine(Tt).inc, [{ id: B, s: 600, v: { n: 'Ana', t: ph, a: A } }]);
assert.strictEqual(ap.decide(B, r1.id, true).code, 404);                   // decidir de novo não duplica
// o estranho responde "também quero": deu esquema entre ele e a amiga (a aproximação segue a regra do sim dela)
assert.deepStrictEqual(esq.like(Tt, B, radar.sees(Tt, B), 10), { code: 200, match: true, par: true });
assert.ok(esq.mine(B).matches.includes(Tt));
assert.ok(!near(B, 10, 0).find((o) => o.id === Tt).m);                      // ainda sem o "aceito me aproximar" dela

// ---- recusar é silêncio
sent.length = 0;
esq.act(B, Tt, 'bye');                                                      // libera a Bia para um novo interesse
const r2 = ap.create(A, { for: B, to: N, t: 'Meu amigo é gente boa, conversa com ele' }); assert.strictEqual(r2.code, 200);
sent.length = 0;
assert.strictEqual(ap.decide(B, r2.id, false).code, 204);
assert.deepStrictEqual(sent, []); assert.deepStrictEqual(esq.mine(N).inc, []);   // ninguém avisado
assert.strictEqual(ap.decide(B, r2.id, true).code, 404);                    // pedido recusado não volta

// ---- qualquer pessoa do app apresenta (não só o Esquematizar), e a frase tem de ser limpa
assert.strictEqual(put(C, 40, 0, ELE, 'Caio'), 204);
assert.strictEqual(gr.join(C, 'Caio', gr.mine(B)[0].k).st, 'in');
const r3 = ap.create(C, { for: B, to: N, t: '  Meu amigo quer te conhecer ‮ <b>oi</b> ' });
assert.strictEqual(r3.code, 200); assert.ok(!/[<>‮]/.test(ap.mine(B).inc.find((x) => x.r === r3.id).t));
// ---- amigo fora do radar não recebe pedido
radar.off(B); assert.strictEqual(ap.create(A, { for: B, to: Tt, t: ph }).code, 403);
// ---- prazo: o pedido vence em 10 min e a amiga não decide mais
assert.strictEqual(put(B, 10, 0, ELA, 'Bia'), 204);
T += 11 * 60_000; assert.strictEqual(ap.decide(B, r3.id, true).code, 404); assert.deepStrictEqual(ap.mine(B).inc, []);

// ================================================================ o estranho recusa o amigo e quer QUEM O APONTOU
T += 3600_000; radar.off(A); radar.off(B); radar.off(Tt); radar.off(N); radar.off(C);
const W = 'ab000007', B2 = 'ba000008', T2 = 'da000009';
const ELAS = { w: 'm', a: 28, tp: ['cv'], sk: ['h'] };                    // quem apresenta, também disponível para esquema
assert.strictEqual(put(W, 0, 0, ELAS, 'Wal'), 204); assert.strictEqual(put(B2, 8, 0, { w: 'm', a: 26, tp: ['cv'], sk: ['h'] }, 'Bel'), 204);
assert.strictEqual(put(T2, 20, 5, ELE, 'Teo'), 204); assert.strictEqual(put(A, 3, 3, ESQ, 'Ana'), 204);
const g2 = gr.create(B2, { n: 'Meninas', pn: 'Bar', lat: mv(0, 0)[0], lng: mv(0, 0)[1], at: T + 3600_000, ap: 'open', nick: 'Bel' });
assert.strictEqual(gr.join(W, 'Wal', g2.k).st, 'in'); assert.strictEqual(gr.join(A, 'Ana', g2.k).st, 'in');
const q1 = ap.create(W, { for: B2, to: T2, t: 'Minha amiga quer ficar com você' }); assert.strictEqual(q1.code, 200);
assert.strictEqual(ap.swap(T2, B2).code, 404);                             // antes de a amiga autorizar não há o que trocar
assert.strictEqual(ap.decide(B2, q1.id, true).code, 200);
sent.length = 0;
assert.strictEqual(ap.swap(Tt, B2).code, 404);                              // outra pessoa não tem apresentação
const sw = ap.swap(T2, B2); assert.strictEqual(sw.code, 200); assert.strictEqual(sw.a, W);
// quem apontou recebe o interesse do estranho (marcado como troca); a amiga NÃO é avisada de nada
assert.deepStrictEqual(sent, [{ to: W, k: 'int', id: T2, s: 600, v: { sw: 1 } }]);
assert.deepStrictEqual(esq.mine(T2).inc, []);                               // o interesse da amiga sai da lista dele
assert.deepStrictEqual(esq.mine(T2).likes.map((x) => x.id), [W]);
assert.strictEqual(ap.swap(T2, B2).code, 404);                              // vale uma vez
// quem apontou responde "também quero": esquema entre os dois
assert.deepStrictEqual(esq.like(W, T2, radar.sees(W, T2), 10), { code: 200, match: true, par: true });
// quem apontou é Esquematizar (sem perfil de paquera): não dá para trocar, e o interesse da amiga fica como estava
esq.act(W, T2, 'bye'); T += 20 * 60_000;
for (const [p, n, e, sg, nm] of [[W, 0, 0, ELAS, 'Wal'], [B2, 8, 0, { w: 'm', a: 26, tp: ['cv'], sk: ['h'] }, 'Bel'], [T2, 20, 5, ELE, 'Teo'], [A, 3, 3, ESQ, 'Ana']]) put(p, n, e, sg, nm);
const T3 = 'db00000a'; assert.strictEqual(put(T3, 22, 6, ELE, 'Téo'), 204);   // outro estranho
const q2 = ap.create(A, { for: B2, to: T3, t: 'Meu amigo quer te conhecer' }); assert.strictEqual(q2.code, 200);
assert.strictEqual(ap.decide(B2, q2.id, true).code, 200);
sent.length = 0;
assert.strictEqual(ap.swap(T3, B2).code, 409);
assert.deepStrictEqual(sent, []); assert.ok(esq.mine(T3).inc.some((i) => i.id === B2));

console.log('apresentar amigos: todos os testes passaram');
