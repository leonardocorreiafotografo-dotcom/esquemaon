'use strict';
const assert = require('assert');
const { createSaidas } = require('./saidas.js');
const { createGrupos } = require('./grupos.js');
let t = 1_700_000_000_000; const now = () => t;
const ev = []; const notify = (to, o) => ev.push([to, o]);
const A = 'aaaaaaa1', B = 'bbbbbbb2', C = 'ccccccc3', D = 'ddddddd4', X = 'eeeeeee5';
const fr = { [A]: [{ id: B, nick: 'Bia' }, { id: C, nick: 'Cris' }] };
const friends = { areFriends: (a, b) => (fr[a] || []).some((m) => m.id === b), friends: (p) => (fr[p] || []).map((m) => ({ f: m.id, id: m.id, nick: m.nick, known: true })) };
const blockedSet = new Set();
const blocked = (a, b) => blockedSet.has(a + b) || blockedSet.has(b + a);
const g = createGrupos({ now, notify, friends, blocked });
const mk = g.create(A, { n: 'Amigas da Vila', lat: -27.6, lng: -48.5, at: t + 3600e3, nick: 'Ana', add: [B, D] });
assert.strictEqual(mk.code, 200);
assert(ev.some(([to, o]) => to === B && o.k === 'gconv'), 'amiga recebe convite do grupo');
assert(!ev.some(([to]) => to === D), 'quem não é amigo não é chamado');
assert.strictEqual(g.mine(B)[0].st, 'invited');
assert.strictEqual(g.mine(B)[0].from, 'Ana');
assert.strictEqual(g.answer(C, mk.id, true), 404);                // não convidada
assert.strictEqual(g.answer(B, mk.id, false), 204);               // hoje não
assert.strictEqual(g.mine(B).length, 0);
assert.strictEqual(g.invite(A, mk.id, C), 204);
assert.strictEqual(g.answer(C, mk.id, true), 204);
assert.strictEqual(g.mine(C)[0].st, 'in');
assert.deepStrictEqual(g.membersOf(A, mk.id).map((m) => m.id).sort(), [A, C].sort());
assert.deepStrictEqual(g.membersOf(X, mk.id), []);

const s = createSaidas({ now, notify, mates: (p) => g.matesOf(p), groupMembers: (p, id) => g.membersOf(p, id).map((m) => ({ key: m.id, nick: m.nick })), blockedKey: blocked });
ev.length = 0;
const r = s.create(A, { pn: 'Bar do Zé', lat: -27.6, lng: -48.5, at: t + 7200e3, nick: 'Ana', to: [B, D], g: [mk.id] });
assert.strictEqual(r.code, 200); assert.strictEqual(r.n, 2);        // B (amiga) + C (grupo); D não é amigo
assert(ev.filter(([, o]) => o.k === 'sai').map(([to]) => to).sort().join() === [B, C].sort().join());
assert.strictEqual(s.mine(B).inc.length, 1);
assert.strictEqual(s.mine(D).inc.length, 0);
assert.strictEqual(s.answer(D, { id: r.id }, true), 404);          // por id só quem foi chamado
ev.length = 0; assert.strictEqual(s.answer(B, { id: r.id }, true), 204);
assert(ev.some(([to, o]) => to === A && o.k === 'saia'));
assert.deepStrictEqual(s.mine(A).out[0].yes, ['Bia']);
assert.strictEqual(s.answer(C, { id: r.id }, false), 204);         // hoje não: some para ela, sem aviso
assert.strictEqual(s.mine(C).inc.length, 0);
assert(s.peek(r.k) && s.peek(r.k).nick === 'Ana');
assert.strictEqual(s.answer(X, { k: r.k, nick: 'Xande' }, true), 204);   // quem abriu o link
assert.deepStrictEqual(s.mine(A).out[0].yes, ['Bia', 'Xande']);
blockedSet.add(A + D); assert.strictEqual(s.answer(D, { k: r.k, nick: 'D' }, true), 404);
assert.strictEqual(s.cancel(B, r.id), 404); assert.strictEqual(s.cancel(A, r.id), 204);
assert.strictEqual(s.peek(r.k), null);
assert.strictEqual(s.create(A, { lat: 99, lng: 0, at: t }).code, 400);
t += 9 * 3600e3; s.tick(); assert.strictEqual(s.mine(A).out.length, 0);
// convite de FESTA: nome, data e marca viajam no convite; vale por meses e some 6 h depois do fim da festa
const f0 = t + 90 * 86400e3, f1 = f0 + 6 * 3600e3;
const rf = s.create(A, { pn: 'Neon Fest', lat: -23.5, lng: -46.6, at: f0, nick: 'Ana', to: [], g: [], fe: { pid: 'abcdef012345', from: f0, until: f1, col: '#ff2d55', lg: 1 } });
assert.strictEqual(rf.code, 200);                                  // 90 dias à frente: só festa com data pode
assert.strictEqual(s.create(A, { pn: 'x', lat: 0, lng: 0, at: f0, nick: 'Ana' }).code, 400);   // sem festa, o limite é 7 dias
const pf = s.peek(rf.k); assert.deepStrictEqual([pf.pn, pf.fe.from, pf.fe.until, pf.fe.lg, pf.fe.pid], ['Neon Fest', f0, f1, 1, 'abcdef012345']);
assert.strictEqual(s.mine(A).out.find((x) => x.id === rf.id).fe.col, '#ff2d55');
t = f1 + 3600e3; s.tick(); assert(s.peek(rf.k));                    // ainda vale logo depois do fim
t = f1 + 7 * 3600e3; s.tick(); assert.strictEqual(s.peek(rf.k), null);
console.log('test-saidas ok');
