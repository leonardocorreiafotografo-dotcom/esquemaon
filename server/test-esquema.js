'use strict';
const assert = require('assert');
const { createRadar } = require('./radar.js');
const { createEsquema, MAX_LIKES } = require('./esquema.js');

let T = 5_000_000;
const sent = [];
let r = null;
const esq = createEsquema({ now: () => T, notify: (to, o) => sent.push({ to, ...o }), groups: { entityId: (p) => r.entityId(p), members: (e) => r.members(e) }, needs: (e) => r.hasWoman(e) });
r = createRadar({ now: () => T, rel: esq });
const JPG = 'data:image/jpeg;base64,' + Buffer.from('foto').toString('base64');
const JPG2 = 'data:image/jpeg;base64,' + Buffer.from('foto2').toString('base64');
const LAT = -27.5954, LNG = -48.548;
const mv = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];
const put = (p, n, e, sg, nick, th) => { const [x, y] = mv(n, e); return r.on(p, { x, y, acc: 10, nick: nick || p.slice(0, 3), thumb: th || JPG, adult: true, r: 100, sg }); };
const near = (p, n = 0, e = 0) => r.near(p, ...mv(n, e));
const ids = (l) => l.filter((o) => o.ph).map((o) => o.id).sort();   // só quem aparece com foto
const like = (p, q, m) => esq.like(p, q, !!r.entityId(p) && r.sees(p, q), m);
const msgs = () => sent.map((m) => m.to + ':' + m.k + ':' + m.id).sort();

// ================================================================ pessoas sozinhas
const LEO = { w: 'h', a: 35, tp: ['cv'], sk: ['m'], rc: 'camisa azul' };
const CAMILA = { w: 'm', a: 27, tp: ['cv', 'dc'], sk: ['h'], rc: 'vestido vermelho' };
const BIA = { w: 'm', a: 24, tp: ['dc'], sk: ['m'] };                  // só quer conhecer mulheres: não combina com Leo

assert.strictEqual(put('aaaaaaaa', 0, 0, { w: 'x', a: 30, sk: ['m'] }), 400);
assert.strictEqual(put('aaaaaaaa', 0, 0, { w: 'h', a: 17, sk: ['m'] }), 400);
assert.strictEqual(put('aaaaaaaa', 0, 0, { w: 'h', a: 30, sk: [] }), 400);
assert.strictEqual(put('aaaaaaaa', 0, 0, { w: 'm', a: 30, sk: ['h', 'c'] }), 400);   // aceita casal sem dizer com quem do casal

assert.strictEqual(put('1eo00000', 0, 0, LEO), 204);
assert.strictEqual(put('ca000000', 20, 15, CAMILA), 204);
assert.strictEqual(put('b1a00000', -20, 10, BIA), 204);
assert.strictEqual(r.on('d0000000', { x: mv(5, 5)[0], y: mv(5, 5)[1], acc: 10, nick: 'App', thumb: JPG, adult: true, r: 100 }), 204);   // app antigo, sem perfil

assert.deepStrictEqual(ids(near('1eo00000')), ['ca000000']);
const c = near('1eo00000')[0];
assert.strictEqual(c.w, 'm'); assert.strictEqual(c.a, '25–29'); assert.deepStrictEqual(c.tp, ['cv', 'dc']);
assert.strictEqual(c.rc, undefined); assert.ok(!c.m);
assert.strictEqual(c.nick, undefined);                                   // nome: só depois do esquema                    // como reconhecer: só depois do esquema
assert.deepStrictEqual(ids(near('b1a00000', -20, 10)), []);
const dl = near('d0000000', 5, 5).find((o) => o.id === '1eo00000');     // invisível (ou app antigo): vê quem usa o sinal só como ponto
assert.ok(dl && dl.ph === 0 && !dl.nick && !dl.th && !dl.w);
const inv = near('1eo00000').find((o) => o.id === 'd0000000');           // e quem está aberto vê o invisível só como ponto
assert.ok(inv && inv.ph === 0 && !inv.nick && !inv.th);

// interesse com prazo (padrão 10 min): a pessoa é avisada na hora e vê quem foi
assert.deepStrictEqual(like('1eo00000', 'ca000000'), { code: 200, match: false, par: true, s: 600 });
assert.deepStrictEqual(sent, [{ to: 'ca000000', k: 'int', id: '1eo00000', s: 600 }]);
assert.deepStrictEqual(esq.mine('ca000000'), { likes: [], par: [], inc: [{ id: '1eo00000', s: 600 }], matches: [], done: [], ap: [], ask: [], chat: {} });
assert.deepStrictEqual(esq.mine('1eo00000').likes, [{ id: 'ca000000', s: 600 }]);
sent.length = 0;
assert.strictEqual(like('1eo00000', 'b1a00000').code, 400);             // não dá para marcar quem não combina

// ponto borrado antes do esquema
const real = { e: 15, n: 20 };
let blur = 0; for (let i = 0; i < 10; i++) { T += 5_000; put('1eo00000', 0, 0, LEO); put('ca000000', 20, 15, CAMILA); const o = near('1eo00000')[0]; blur = Math.max(blur, Math.hypot(o.e - real.e, o.n - real.n)); }
assert.ok(blur > 1, 'antes do esquema precisa ser aproximado');

// dos dois: deu esquema, ponto exato só entre os dois
assert.deepStrictEqual(like('ca000000', '1eo00000'), { code: 200, match: true, par: true });
assert.strictEqual(near('1eo00000').find((o) => o.id === 'ca000000').nick, 'ca0');   // deu esquema: o nome aparece
assert.deepStrictEqual(msgs(), ['1eo00000:esq:ca000000', 'ca000000:esq:1eo00000']);
// aproximação: deu esquema, mas a linha e o ponto exato só ligam depois do sim dela (Camila é a mulher do encontro)
T += 5_000; put('1eo00000', 0, 0, LEO); put('ca000000', 20, 15, CAMILA);
let off = near('1eo00000').find((o) => o.id === 'ca000000');
assert.ok(!off.m && off.rc === undefined && off.nick === 'ca0');          // chat e nome sim; ponto exato e roupa não
assert.ok(esq.approached === undefined || !esq.approached('1eo00000', 'ca000000'));
assert.deepStrictEqual(esq.mine('ca000000').ask, ['1eo00000']);           // falta o sim dela...
assert.deepStrictEqual(esq.mine('1eo00000').ask, []);                     // ...e ele não tem o que decidir
assert.deepStrictEqual(esq.mine('1eo00000').ap, []);
sent.length = 0;
assert.strictEqual(esq.act('1eo00000', 'ca000000', 'going'), 409);        // ninguém "vai até" antes do sim dela
assert.strictEqual(esq.act('ca000000', '1eo00000', 'come'), 409);
assert.strictEqual(esq.act('1eo00000', 'ca000000', 'ok'), 403);          // ele não libera nada
assert.deepStrictEqual(sent, []);
assert.strictEqual(esq.say('1eo00000', 'ca000000', 'oi').code, 200);       // o chat segue normal
sent.length = 0;
assert.strictEqual(esq.act('ca000000', '1eo00000', 'ok'), 204);           // ela aceita se aproximar
assert.deepStrictEqual(sent, [{ to: '1eo00000', k: 'ap', id: 'ca000000', on: 1 }]);
assert.strictEqual(esq.act('ca000000', '1eo00000', 'ok'), 204);           // repetir não faz nada
assert.deepStrictEqual(esq.mine('ca000000').ap, ['1eo00000']); assert.deepStrictEqual(esq.mine('ca000000').ask, []);
const ex = near('1eo00000')[0];
assert.strictEqual(ex.m, 1); assert.strictEqual(ex.rc, 'vestido vermelho'); assert.ok(Math.hypot(ex.e - real.e, ex.n - real.n) < 0.5);
assert.strictEqual(put('a0000000', 10, -30, { w: 'h', a: 40, tp: ['cv'], sk: ['m'] }), 204);
const cc = near('a0000000', 10, -30).find((o) => o.id === 'ca000000'); assert.ok(cc && !cc.m);   // para os outros, continua aproximado

// recados
sent.length = 0;
assert.strictEqual(esq.act('1eo00000', 'ca000000', 'going'), 204);
assert.deepStrictEqual(sent, [{ to: 'ca000000', k: 'act', id: '1eo00000', a: 'going' }]);
assert.strictEqual(esq.act('1eo00000', 'a0000000', 'going'), 403);
assert.strictEqual(esq.act('1eo00000', 'ca000000', 'xss'), 400);

// desistir e bloquear
sent.length = 0;
assert.strictEqual(esq.act('ca000000', '1eo00000', 'bye'), 204);
assert.deepStrictEqual(sent, [{ to: '1eo00000', k: 'fim', id: 'ca000000' }]);
assert.ok(!near('1eo00000').some((o) => o.id === 'ca000000'));             // desistiu: os dois somem um para o outro
assert.strictEqual(like('1eo00000', 'ca000000').code, 400);
assert.strictEqual(esq.block('ca000000', '1eo00000'), 204);
assert.ok(!near('1eo00000').some((o) => o.id === 'ca000000'));
assert.ok(!near('ca000000', 20, 15).some((o) => o.id === '1eo00000'));
assert.strictEqual(esq.like('1eo00000', 'ca000000', true).code, 409);    // bloqueado
['1eo00000', 'ca000000', 'b1a00000', 'a0000000', 'd0000000'].forEach((p) => r.off(p));

// ================================================================ casal: cada um no próprio celular, vira um perfil só
T += 60_000; sent.length = 0;
const CK = '0123456789abcdef';
// "casal só com meninas": ela fica com mulher e homem, ele fica com mulher
const ELA = { w: 'c', a: 34, tp: ['cs', 'cv', 'fc'], sk: ['m', 'c'], g: 'm', rl: ['m', 'h'], ck: CK, rc: 'vestido preto' };
const ELE = { w: 'c', a: 36, tp: ['cs', 'fc'], sk: ['m'], g: 'h', rl: ['m'], ck: CK, rc: 'camisa branca' };
assert.strictEqual(put('e1a00000', 0, 0, { ...ELA, ck: 'xyz' }), 400);
assert.strictEqual(put('e1a00000', 0, 0, { ...ELA, rl: [] }), 400);

// mulher que aceita casal e se relaciona com ele; mulher que aceita casal e quer ela; mulher que não aceita casal;
// homem que aceita casal (o casal só sai com meninas); outro casal
const JOANA = { w: 'm', a: 29, tp: ['fc'], sk: ['h', 'c'], cr: ['h'] };
const ANA = { w: 'm', a: 31, tp: ['fc'], sk: ['c'], cr: ['m'] };
const LU = { w: 'm', a: 26, tp: ['cv'], sk: ['h'] };
const RAFA = { w: 'h', a: 33, tp: ['fc'], sk: ['m', 'c'], cr: ['m'] };
const CK2 = 'fedcba9876543210';
const OUTRA = { w: 'c', a: 30, tp: ['cs'], sk: ['c'], g: 'm', rl: ['m'], ck: CK2 };
const OUTRO = { w: 'c', a: 32, tp: ['cs'], sk: ['c'], g: 'h', rl: ['m'], ck: CK2 };

assert.strictEqual(put('e1a00000', 0, 0, ELA, 'Lu', JPG), 204);
assert.strictEqual(put('10a00000', 10, 10, JOANA, 'Joana'), 204);
assert.strictEqual(put('a1a00000', -10, 10, ANA, 'Ana'), 204);
assert.strictEqual(put('1u000000', 10, -10, LU, 'Lu2'), 204);
assert.strictEqual(put('9afa0000', -10, -10, RAFA, 'Rafa'), 204);

// só um do casal entrou: o casal não aparece para ninguém e ele não vê ninguém
assert.strictEqual(r.coupleState('e1a00000'), 1);
assert.deepStrictEqual(near('e1a00000'), []);
assert.ok(!near('10a00000', 10, 10).some((o) => o.w === 'c'));
assert.strictEqual(r.entityId('e1a00000'), null);
assert.strictEqual(like('e1a00000', '10a00000').code, 400);

// o par entrou: um perfil só, com as duas fotos
assert.strictEqual(put('e1e00000', 2, 1, ELE, 'Dani', JPG2), 204);
assert.strictEqual(r.coupleState('e1e00000'), 2);
const C = r.entityId('e1a00000'); assert.strictEqual(C, r.entityId('e1e00000')); assert.strictEqual(C, 'e1a00000');
assert.deepStrictEqual(r.members(C).sort(), ['e1a00000', 'e1e00000']);
const seen = near('10a00000', 10, 10).find((o) => o.w === 'c');
assert.ok(seen && seen.id === C); assert.strictEqual(seen.nick, undefined);   // nome do casal só depois do esquema
 assert.strictEqual(seen.th, JPG); assert.strictEqual(seen.th2, JPG2);
assert.deepStrictEqual(seen.mb.map((m) => m.g + ':' + m.rl.join('')), ['m:mh', 'h:m']);
assert.deepStrictEqual(seen.sk, ['m']);                                   // o casal procura só o que os dois aceitam
assert.deepStrictEqual(seen.tp, ['cs', 'fc']);
assert.strictEqual(seen.rc, undefined);
assert.strictEqual(near('10a00000', 10, 10).filter((o) => o.w === 'c').length, 1);   // aparece uma vez só

// quem vê o casal
const sees = (p, n, e) => near(p, n, e).some((o) => o.id === C);
assert.ok(sees('10a00000', 10, 10), 'Joana: aceita casal e fica com ele (que fica com mulher)');
assert.ok(sees('a1a00000', -10, 10), 'Ana: aceita casal e fica com ela (que fica com mulher)');
assert.ok(!sees('1u000000', 10, -10), 'Lu2 não aceita casal');
assert.ok(!sees('9afa0000', -10, -10), 'Rafa: o casal só sai com meninas');
// e o casal vê Joana e Ana (os dois celulares veem a mesma lista)
assert.deepStrictEqual(ids(near('e1a00000')), ['10a00000', 'a1a00000']);
assert.deepStrictEqual(ids(near('e1e00000', 2, 1)), ['10a00000', 'a1a00000']);
const jo = near('e1a00000').find((o) => o.id === '10a00000'); assert.deepStrictEqual(jo.cr, ['h']);   // o casal sabe com quem dela ela quer
// "ela do casal só fica com homem": Ana (quer ela) some
assert.strictEqual(put('e1a00000', 0, 0, { ...ELA, rl: ['h'] }, 'Lu'), 204);
assert.ok(!sees('a1a00000', -10, 10)); assert.ok(sees('10a00000', 10, 10));
assert.strictEqual(put('e1a00000', 0, 0, ELA, 'Lu'), 204);

// casal com casal: os dois casais aceitam casal; ela (deste) fica com mulher, ela (do outro) fica com mulher
assert.strictEqual(put('0a000000', 30, 0, OUTRA, 'Bel'), 204); assert.strictEqual(put('0b000000', 31, 0, OUTRO, 'Caio'), 204);
assert.ok(!near('0a000000', 30, 0).some((o) => o.id === C), 'este casal procura só meninas (ele não aceita casal)');
assert.strictEqual(put('e1e00000', 2, 1, { ...ELE, sk: ['m', 'c'] }, 'Dani', JPG2), 204);
assert.ok(near('0a000000', 30, 0).some((o) => o.id === C), 'agora os dois aceitam casal');
assert.ok(near('e1a00000').some((o) => o.id === r.entityId('0a000000')));

// esquema do casal: só vale com o sim dos dois
sent.length = 0;
assert.deepStrictEqual(like('10a00000', C), { code: 200, match: false, par: true, s: 600 });   // Joana marca o casal: os dois sabem
assert.deepStrictEqual(msgs(), ['e1a00000:int:10a00000', 'e1e00000:int:10a00000']);
sent.length = 0;
assert.deepStrictEqual(like('e1a00000', '10a00000'), { code: 200, match: false, par: false });   // ela marca: falta ele
assert.deepStrictEqual(msgs(), ['e1e00000:par:10a00000']);            // ele fica sabendo que o par curtiu
assert.deepStrictEqual(esq.mine('e1e00000').par, ['10a00000']);
sent.length = 0;
assert.deepStrictEqual(like('e1e00000', '10a00000'), { code: 200, match: true, par: true });     // ele também: deu esquema
assert.deepStrictEqual(msgs(), ['10a00000:esq:' + C, 'e1a00000:esq:10a00000', 'e1e00000:esq:10a00000']);
assert.ok(!near('10a00000', 10, 10).find((o) => o.id === C).m);          // o casal tem mulher: sem o sim dela, nada de ponto exato
assert.ok(!near('e1e00000', 2, 1).find((o) => o.id === '10a00000').m);
assert.strictEqual(esq.act('10a00000', C, 'come'), 409);
assert.strictEqual(esq.act('e1a00000', '10a00000', 'ok'), 204);          // a mulher do casal aceita (Joana também tem mulher: as duas partes aceitam)
assert.ok(!near('10a00000', 10, 10).find((o) => o.id === C).m);          // falta a Joana
assert.strictEqual(esq.act('10a00000', C, 'ok'), 204);
assert.strictEqual(near('10a00000', 10, 10).find((o) => o.id === C).m, 1);
assert.strictEqual(near('10a00000', 10, 10).find((o) => o.id === C).rc, 'vestido preto / camisa branca');
assert.strictEqual(near('e1e00000', 2, 1).find((o) => o.id === '10a00000').m, 1);
assert.deepStrictEqual(esq.mine('e1e00000').matches, ['10a00000']);
// recado da Joana chega aos dois; recado dele chega a ela e ao par
sent.length = 0;
assert.strictEqual(esq.act('10a00000', C, 'come'), 204);
assert.deepStrictEqual(msgs(), ['e1a00000:act:10a00000', 'e1e00000:act:10a00000']);
sent.length = 0;
assert.strictEqual(esq.act('e1e00000', '10a00000', 'going'), 204);
assert.deepStrictEqual(msgs(), ['10a00000:act:' + C, 'e1a00000:act:10a00000']);
// um terceiro com a mesma chave do casal: o casal some (nunca vira trio por engano)
assert.strictEqual(put('e1f00000', 1, 1, { ...ELE, g: 'm' }, 'X'), 204);
assert.ok(!sees('10a00000', 10, 10));
r.off('e1f00000');
assert.ok(sees('10a00000', 10, 10));

// ================================================================ limite e prazo
['10a00000', 'a1a00000', '1u000000', '9afa0000', 'e1a00000', 'e1e00000', '0a000000', '0b000000'].forEach((p) => r.off(p));
for (let i = 0; i < MAX_LIKES; i++) { const q = (0x10000000 + i).toString(16); esq.like('f0000000', q, true); esq.unlike('f0000000', q); }   // um por vez
assert.strictEqual(esq.like('f0000000', 'ffffffff', true).code, 429);
T += 13 * 3600_000; esq.tick();
assert.strictEqual(esq.like('f0000000', 'ffffffff', true).code, 200);     // noite nova
assert.deepStrictEqual(esq.mine('1eo00000'), { likes: [], par: [], inc: [], matches: [], done: [], ap: [], ask: [], chat: {} });

// ================================================================ prazo, "agora não" e ocultar
['10a00000', 'a1a00000', '1u000000', '9afa0000', 'e1a00000', 'e1e00000', '0a000000', '0b000000'].forEach((p) => r.off(p));
T += 60_000; sent.length = 0;
const H = { w: 'h', a: 30, tp: ['cv'], sk: ['m'] }, M = { w: 'm', a: 28, tp: ['cv'], sk: ['h'] };
put('a1000000', 0, 0, H); put('b1000000', 10, 0, M); put('b2000000', -10, 0, M); put('b3000000', 0, 10, M);
const vis = (p, q, n = 0, e = 0) => near(p, n, e).some((o) => o.id === q && o.ph);
// "agora não": ela some para ele só no fim do prazo; ele some para ela na hora
assert.strictEqual(like('a1000000', 'b1000000', 5).s, 300);                 // prazo escolhido: 5 min
assert.strictEqual(esq.hide('b1000000', 'a1000000'), 204);
assert.ok(!vis('b1000000', 'a1000000', 10, 0));
assert.ok(vis('a1000000', 'b1000000'));                                      // para ele nada mudou...
assert.deepStrictEqual(esq.mine('b1000000').inc, []);
assert.deepStrictEqual(esq.mine('a1000000').likes, [{ id: 'b1000000', s: 300 }]);
assert.strictEqual(like('b1000000', 'a1000000').code, 400);                  // ela não pode mais marcar
T += 299_000; put('a1000000', 0, 0, H); put('b1000000', 10, 0, M); put('b2000000', -10, 0, M); put('b3000000', 0, 10, M);
assert.ok(vis('a1000000', 'b1000000'));
T += 2_000;
assert.ok(!vis('a1000000', 'b1000000'));                                     // ...até o fim do prazo: some
assert.deepStrictEqual(esq.mine('a1000000').likes, []);
// sem resposta: no fim do prazo os dois somem um para o outro (igual à recusa para quem marcou)
assert.strictEqual(like('a1000000', 'b2000000', 5).code, 200);
assert.ok(vis('b2000000', 'a1000000', -10, 0));
T += 301_000; put('a1000000', 0, 0, H); put('b2000000', -10, 0, M); put('b3000000', 0, 10, M);
assert.ok(!vis('a1000000', 'b2000000')); assert.ok(!vis('b2000000', 'a1000000', -10, 0));
assert.strictEqual(like('b2000000', 'a1000000').code, 400);                  // e não dá para marcar depois que venceu
// ocultar (triagem) antes de qualquer interesse: somem na hora, em silêncio
sent.length = 0;
assert.strictEqual(esq.hide('b3000000', 'a1000000'), 204);
assert.ok(!vis('a1000000', 'b3000000')); assert.ok(!vis('b3000000', 'a1000000', 0, 10));
assert.strictEqual(like('a1000000', 'b3000000').code, 400);
assert.deepStrictEqual(sent, []);
// respondeu "também quero" dentro do prazo: deu esquema
put('b4000000', 5, 5, M); sent.length = 0;
assert.strictEqual(like('a1000000', 'b4000000', 20).s, 1200);
T += 600_000; put('a1000000', 0, 0, H); put('b4000000', 5, 5, M);
assert.ok(like('b4000000', 'a1000000').match);
assert.deepStrictEqual(msgs(), ['a1000000:esq:b4000000', 'b4000000:esq:a1000000', 'b4000000:int:a1000000']);
T += 3_600_000; put('a1000000', 0, 0, H); put('b4000000', 5, 5, M);
assert.ok(vis('a1000000', 'b4000000'));                                      // esquema não vence com o prazo do interesse
// um interesse por vez: com o esquema em andamento, nada de interesse novo até concluir o encontro
put('b5000000', 3, 3, M); sent.length = 0;
assert.deepStrictEqual(like('a1000000', 'b5000000'), { code: 423, busy: 'esq', id: 'b4000000' });
assert.deepStrictEqual(sent, []);
// chat do encontro: 5 mensagens de cada lado, até 140 caracteres
assert.deepStrictEqual(esq.say('a1000000', 'b4000000', '  Oi!\n  Tô no\u202e balcão  '), { code: 200, left: 4 });
assert.deepStrictEqual(sent, [{ to: 'b4000000', k: 'msg', id: 'a1000000', t: 'Oi! Tô no balcão' }]);
assert.strictEqual(esq.say('a1000000', 'b4000000', 'x'.repeat(300)).left, 3);
assert.strictEqual(esq.mine('a1000000').chat.b4000000[1].t.length, 140);
for (const n of [2, 1, 0]) assert.strictEqual(esq.say('a1000000', 'b4000000', 'msg ' + n).left, n);
assert.strictEqual(esq.say('a1000000', 'b4000000', 'mais uma').code, 429);
assert.strictEqual(esq.say('b4000000', 'a1000000', '   ').code, 400);
assert.strictEqual(esq.say('b4000000', 'a1000000', 'Te vi 👋').code, 200);
assert.deepStrictEqual(esq.mine('b4000000').chat.a1000000.map((x) => x.me), [0, 0, 0, 0, 0, 1]);
assert.strictEqual(esq.say('b5000000', 'a1000000', 'oi').code, 403);         // só quem deu esquema
// "nos encontramos": encontro concluído, chat fechado, libera interesse novo
sent.length = 0;
assert.strictEqual(esq.act('b4000000', 'a1000000', 'met'), 204);
assert.deepStrictEqual(msgs(), ['a1000000:met:b4000000']);
assert.deepStrictEqual(esq.mine('a1000000').done, ['b4000000']);
assert.strictEqual(esq.say('a1000000', 'b4000000', 'oi').code, 403);
// desistir do interesse antes da resposta
sent.length = 0;
like('a1000000', 'b5000000', 10); esq.unlike('a1000000', 'b5000000');
assert.deepStrictEqual(msgs(), ['b5000000:int:a1000000', 'b5000000:xint:a1000000']);
assert.ok(!vis('a1000000', 'b5000000')); assert.deepStrictEqual(esq.mine('b5000000').inc, []);
// esperando resposta, não marca outro; responder "também quero" a quem já marcou cancela o que esperava
put('b6000000', 4, 4, M); put('b7000000', 6, 6, M); put('b9000000', 7, 7, M); sent.length = 0;
assert.strictEqual(like('b9000000', 'a1000000', 10).s, 600);                 // b9 também quer conhecer a1
assert.strictEqual(like('a1000000', 'b6000000', 10).s, 600);
assert.deepStrictEqual(like('a1000000', 'b7000000'), { code: 423, busy: 'int', id: 'b6000000' });
assert.strictEqual(like('b7000000', 'a1000000', 10).s, 600);
sent.length = 0;
assert.ok(like('a1000000', 'b7000000').match);
assert.deepStrictEqual(msgs(), ['a1000000:esq:b7000000', 'b6000000:xint:a1000000', 'b7000000:esq:a1000000']);
assert.deepStrictEqual(esq.mine('a1000000').likes, []); assert.deepStrictEqual(esq.mine('b6000000').inc, []);
assert.deepStrictEqual(esq.mine('a1000000').inc, []);                         // deu esquema: quem esperava sai da lista
assert.ok(!vis('a1000000', 'b9000000')); assert.ok(vis('b9000000', 'a1000000', 7, 7));   // b9 só percebe no fim do prazo
// desistir do encontro também libera
assert.strictEqual(esq.act('a1000000', 'b7000000', 'bye'), 204);
put('b8000000', 2, 2, M);
assert.strictEqual(like('a1000000', 'b8000000').code, 200);
['a1000000', 'b1000000', 'b2000000', 'b3000000', 'b4000000', 'b5000000', 'b6000000', 'b7000000', 'b8000000', 'b9000000'].forEach((p) => r.off(p));

// ================================================================ dentro e fora de um lugar
['1eo00000', 'ca000000', 'b1a00000', 'd0000000', 'a0000000'].forEach((p) => r.off(p));
const PL = 'aaaaaaaaaaaa', PL2 = 'bbbbbbbbbbbb';
const at = (p, n, e, sg, pl, pub, vis = true) => { const [x, y] = mv(n, e); return r.on(p, { x, y, acc: 10, nick: p.slice(0, 3), thumb: vis ? JPG : '', adult: true, r: 100, sg: vis ? sg : undefined, vis, pl, pub }); };
const H1 = { w: 'h', a: 30, tp: ['cv'], sk: ['m'] }, M1 = { w: 'm', a: 28, tp: ['cv'], sk: ['h'] };
// dentro (padrão: só dentro) x fora
assert.strictEqual(at('d1000000', 0, 0, H1, PL), 204);
assert.strictEqual(at('d2000000', 5, 5, M1, PL), 204);
assert.strictEqual(at('f1000000', 40, 0, M1, null), 204);
assert.deepStrictEqual(ids(near('d1000000')), ['d2000000']);                  // dentro vê dentro, não vê fora
assert.deepStrictEqual(ids(near('f1000000', 40, 0)), []);                     // fora não vê quem está só dentro
assert.strictEqual(near('d2000000', 5, 5).find((o) => o.id === 'd1000000').pl, PL);
assert.ok(!r.sees('f1000000', 'd1000000') && !r.sees('d1000000', 'f1000000'));   // e nem dá para curtir
// quem está dentro "só aqui dentro" vê os de fora como PONTOS (sem foto, sem nome); os de fora não o veem
{ const o = near('d1000000').find((q) => q.id === 'f1000000'); assert.ok(o && !o.ph && !o.th && !o.nick && !o.w); }
assert.ok(!near('f1000000', 40, 0).some((q) => q.id === 'd1000000'));
// dentro liga "ver e ser visto por quem está fora"
assert.strictEqual(at('d1000000', 0, 0, H1, PL, true), 204);
assert.deepStrictEqual(ids(near('d1000000')), ['d2000000', 'f1000000']);
assert.deepStrictEqual(ids(near('f1000000', 40, 0)), ['d1000000']);           // fora vê só quem ligou
assert.ok(r.sees('f1000000', 'd1000000'));
// outro lugar: os dois precisam ter ligado
assert.strictEqual(at('f1000000', 40, 0, M1, PL2), 204);
assert.deepStrictEqual(ids(near('d1000000')), ['d2000000']);
assert.strictEqual(at('f1000000', 40, 0, M1, PL2, true), 204);
assert.deepStrictEqual(ids(near('d1000000')), ['d2000000', 'f1000000']);
// invisível dentro (só dentro): ponto só para quem está dentro
assert.strictEqual(at('i1000000', 3, 3, null, PL, false, false), 204);
assert.ok(near('d2000000', 5, 5).some((o) => o.id === 'i1000000' && !o.ph));
assert.strictEqual(at('f2000000', 50, 0, H1, null), 204);
assert.ok(!near('f2000000', 50, 0).some((o) => o.id === 'i1000000'));
assert.ok(near('i1000000', 3, 3).some((o) => o.id === 'f2000000' && !o.ph));  // os de fora aparecem só como ponto
assert.ok(near('i1000000', 3, 3).some((o) => o.id === 'd2000000'));
// esquema feito continua se vendo mesmo com um entrando num lugar
assert.strictEqual(at('f1000000', 40, 0, M1, null), 204);
assert.ok(esq.like('d1000000', 'f1000000', true).code === 200 && esq.like('f1000000', 'd1000000', true).match);
assert.strictEqual(esq.act('f1000000', 'd1000000', 'ok'), 204);        // ela aceita se aproximar: o esquema liga o ponto exato
assert.strictEqual(at('d1000000', 0, 0, H1, PL), 204);                        // desligou: só dentro
assert.strictEqual(near('d1000000').find((o) => o.id === 'f1000000').m, 1);   // o esquema continua
assert.strictEqual(near('f1000000', 40, 0).find((o) => o.id === 'd1000000').m, 1);
['d1000000', 'd2000000', 'f1000000', 'f2000000', 'i1000000'].forEach((p) => r.off(p));

// sem mulher no encontro (dois homens): a aproximação já nasce ligada e não há 'ok' para dar
const HH = { w: 'h', a: 30, tp: ['cv'], sk: ['h'] };
assert.strictEqual(put('aa100000', 0, 0, HH), 204); assert.strictEqual(put('aa200000', 10, 0, HH), 204);
assert.ok(esq.like('aa100000', 'aa200000', true).code === 200 && esq.like('aa200000', 'aa100000', true).match);
assert.strictEqual(near('aa100000').find((o) => o.id === 'aa200000').m, 1);
assert.deepStrictEqual(esq.mine('aa100000').ask, []); assert.deepStrictEqual(esq.mine('aa100000').ap, ['aa200000']);
assert.strictEqual(esq.act('aa100000', 'aa200000', 'ok'), 403);
assert.strictEqual(esq.act('aa100000', 'aa200000', 'going'), 204);
['aa100000', 'aa200000'].forEach((p) => r.off(p));

console.log('esquema e casal: todos os testes passaram');
