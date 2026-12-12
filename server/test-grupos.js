'use strict';
const assert = require('assert');
const { createGrupos } = require('./grupos.js');
const { createRadar } = require('./radar.js');

let T = 10_000_000_000;
const sent = [];
const gr = createGrupos({ now: () => T, notify: (to, o) => sent.push({ to, ...o }), dayThumb: (p) => radar.dayThumb(p) });
const radar = createRadar({ now: () => T, grupos: gr });
const JPG = 'data:image/jpeg;base64,' + Buffer.from('foto').toString('base64');
const LAT = -27.5954, LNG = -48.548;
const mv = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];
const SG = { w: 'h', a: 30, tp: ['cv'], sk: ['h'] };
const put = (p, n, e, sg) => { const [x, y] = mv(n, e); return radar.on(p, { x, y, acc: 10, nick: p.slice(0, 3), thumb: JPG, adult: true, r: 100, sg: sg || SG }); };
const near = (p, n = 0, e = 0) => radar.near(p, ...mv(n, e));
const [PX, PY] = mv(0, 0);
const AT = T + 3600_000;                                               // daqui a 1 h
const base = { n: 'Amigas da Vila', pn: 'Bar do Zé', lat: PX, lng: PY, at: AT, w: 60 };
const A = 'aa000001', B = 'bb000002', C = 'cc000003', D = 'dd000004', X = 'ee000005';

// ---- criar: validações
assert.strictEqual(gr.create(A, { ...base, n: 'x' }).code, 400);                // nome curto
assert.strictEqual(gr.create(A, { ...base, n: 'puta que pariu' }).code, 400);   // nome impróprio
assert.strictEqual(gr.create(A, { ...base, lat: 99 }).code, 400);
assert.strictEqual(gr.create(A, { ...base, at: T - 5 * 3600_000 }).code, 400);  // horário velho
const g = gr.create(A, { ...base, nick: 'Ana' });
assert.strictEqual(g.code, 200); assert.ok(/^[0-9a-f]{12}$/.test(g.id) && /^[0-9a-f]{24}$/.test(g.k));
const g2 = gr.create(A, base), g3 = gr.create(A, base);
assert.strictEqual(g2.code, 200); assert.strictEqual(g3.code, 200); assert.strictEqual(gr.create(A, base).code, 429);   // até 3 por criador
gr.end(A, g2.id); gr.end(A, g3.id);

// ---- o link mostra o grupo, nunca a gente
assert.deepStrictEqual(gr.peek(g.k), { n: 'Amigas da Vila', pn: 'Bar do Zé', at: AT, w: 60, ap: 'approve', closed: false });
assert.strictEqual(gr.peek('0'.repeat(24)), null);
assert.deepStrictEqual(gr.mine(B), []);                                           // quem não é membro não vê nada

// ---- entrada com aprovação (padrão)
sent.length = 0;
assert.deepStrictEqual(gr.join(B, 'Bia', g.k), { code: 200, st: 'pending', id: g.id });
assert.deepStrictEqual(sent, [{ to: A, k: 'gpend', id: B, g: g.id }]);
assert.deepStrictEqual(gr.join(B, 'Bia', g.k).st, 'pending');                     // repetir não duplica
assert.deepStrictEqual(gr.mine(B), [{ id: g.id, n: 'Amigas da Vila', pn: 'Bar do Zé', at: AT, st: 'pending' }]);   // espera: sem lista
assert.deepStrictEqual(gr.mine(A)[0].pend, [{ id: B, nick: 'Bia' }]);
assert.strictEqual(gr.decide(B, g.id, B, true), 403);                             // só o criador decide
sent.length = 0;
assert.strictEqual(gr.decide(A, g.id, B, true), 204);
assert.deepStrictEqual(sent, [{ to: B, k: 'gin', id: A, g: g.id }]);
assert.deepStrictEqual(gr.mine(B)[0].mem.map((m) => m.nick), ['Ana', 'Bia']);     // membro vê só apelidos
assert.ok(!('k' in gr.mine(B)[0]));                                               // convite só do criador: B não recebe o link
assert.ok(JSON.stringify(gr.mine(A)).indexOf('thumb') < 0 && JSON.stringify(gr.mine(A)).indexOf('data:image') < 0);   // sem fotos

// ---- recusar também barra
assert.strictEqual(gr.join(C, 'Cá', g.k).st, 'pending');
assert.strictEqual(gr.decide(A, g.id, C, false), 204);
assert.strictEqual(gr.join(C, 'Cá', g.k).code, 403);

// ---- quem pode convidar muda no caminho
assert.strictEqual(gr.set(B, g.id, { inv: 'members' }), 403);                     // só o criador muda regra
assert.strictEqual(gr.set(A, g.id, { inv: 'members' }), 204);
assert.strictEqual(gr.mine(B)[0].k, g.k);                                         // agora B recebe o link
assert.strictEqual(gr.set(A, g.id, { inv: 'owner' }), 204);                       // volta: o link antigo morre
assert.ok(!('k' in gr.mine(B)[0]));
assert.strictEqual(gr.peek(g.k), null);
const k2 = gr.mine(A)[0].k; assert.notStrictEqual(k2, g.k); assert.ok(gr.peek(k2));

// ---- aberto, fechar e reabrir, pendentes entram ao abrir
assert.strictEqual(gr.join(D, 'Dê', k2).st, 'pending');
assert.strictEqual(gr.set(A, g.id, { closed: true }), 204);
assert.strictEqual(gr.join(X, 'Xis', k2).code, 423);                              // fechado: ninguém novo
assert.strictEqual(gr.peek(k2).closed, true);
assert.strictEqual(gr.set(A, g.id, { closed: false, ap: 'open' }), 204);          // abriu: quem esperava entra
assert.ok(gr.mine(D)[0].mem.some((m) => m.id === D));
assert.deepStrictEqual(gr.join(X, 'Xis', k2), { code: 200, st: 'in', id: g.id });  // aberto: entra direto

// ---- remover membro: sai e não volta
sent.length = 0;
assert.strictEqual(gr.kick(B, g.id, X), 403); assert.strictEqual(gr.kick(A, g.id, A), 404);
assert.strictEqual(gr.kick(A, g.id, X), 204);
assert.deepStrictEqual(sent, [{ to: X, k: 'gout', id: A, g: g.id }]);
assert.deepStrictEqual(gr.mine(X), []); assert.strictEqual(gr.join(X, 'Xis', k2).code, 403);
// sair sozinho
assert.strictEqual(gr.leave(D, g.id), 204);
assert.deepStrictEqual(gr.mine(D), []); assert.strictEqual(gr.join(D, 'Dê', k2).code, 403);   // quem sai não volta
assert.strictEqual(gr.leave(D, g.id), 404);
// o criador também sai: o grupo passa para o membro mais antigo (e ele não volta)
const t1 = gr.create(X, { ...base, n: 'Troca de criadora', ap: 'open', nick: 'Xis' });
T += 1000; assert.strictEqual(gr.join(B, 'Bia', t1.k).st, 'in'); T += 1000; assert.strictEqual(gr.join(C, 'Cá', t1.k).st, 'in');
sent.length = 0;
assert.strictEqual(gr.leave(X, t1.id), 204);
assert.deepStrictEqual(sent, [{ to: B, k: 'gown', id: X, g: t1.id }]);
const mt = (p) => gr.mine(p).find((x) => x.id === t1.id);
assert.strictEqual(mt(B).own, 1); assert.strictEqual(mt(C).own, 0); assert.strictEqual(mt(X), undefined);
assert.strictEqual(gr.join(X, 'Xis', mt(B).k).code, 403);
assert.strictEqual(gr.set(X, t1.id, { closed: true }), 403);                         // quem saiu não manda mais
// sem ninguém, o grupo acaba
assert.strictEqual(gr.leave(C, t1.id), 204); assert.strictEqual(gr.leave(B, t1.id), 204); assert.strictEqual(gr.peek(t1.k), null);

// ================================================================ no radar
// membros: A (criador), B. Fora do grupo: X. Ponto de encontro em (0,0), raio 60 m.
const mem = gr.mine(A)[0].mem.map((m) => m.id).sort(); assert.deepStrictEqual(mem, [A, B]);
assert.strictEqual(put(A, 10, 0), 204); assert.strictEqual(put(B, 200, 0), 204); assert.strictEqual(put(X, 20, 0), 204);
// antes do horário (mais de 1 h + tolerância): nada colorido
T -= 4 * 3600_000; assert.ok(!near(A).some((o) => o.gr)); T += 4 * 3600_000;
// B ainda longe do ponto (200 m): sem cor
assert.ok(!near(A).some((o) => o.gr));
// B chega ao ponto: A vê B com cor e apelido; X (fora) NÃO vê cor
assert.strictEqual(put(B, 30, 0), 204);
const b = near(A).find((o) => o.id === B);
assert.ok(b && b.gr === g.id && b.gc === gr.mine(A)[0].color && b.gn === 'Bia');
assert.ok(!b.th && !b.th2);                                                       // sem foto
assert.ok(!near(X).some((o) => o.gr), 'quem não é do grupo nunca vê a cor');
assert.ok(!near(X).find((o) => o.id === B)?.gn);                                  // nem o apelido do grupo
// B vê A (que está dentro do raio) com a cor
assert.ok(near(B, 30, 0).find((o) => o.id === A)?.gr === g.id);
// quem NÃO chegou ao ponto não ganha cor: A sai do raio
assert.strictEqual(put(A, 150, 0), 204); assert.ok(!near(B, 30, 0).find((o) => o.id === A)?.gr);
assert.strictEqual(put(A, 10, 0), 204);
// removido some da camada
assert.strictEqual(gr.kick(A, g.id, B), 204); assert.ok(!near(A).some((o) => o.gr));
// depois de 12 h do horário, o grupo some
T += 14 * 3600_000; gr.tick(); assert.deepStrictEqual(gr.mine(A), []);

// ================================================================ fotos: provisória antes do dia, foto do dia no dia
const JPG2 = 'data:image/jpeg;base64,' + Buffer.from('foto-do-dia').toString('base64');
const far = gr.create(A, { ...base, at: T + 3 * 86400_000, nick: 'Ana', ap: 'open' });            // criado 3 dias antes
assert.strictEqual(gr.join(B, 'Bia', far.k).st, 'in');
const pic = (p) => gr.pics(p, far.id);
assert.strictEqual(gr.photo(B, far.id, JPG), 204);                                                 // provisória, antes do dia
assert.strictEqual(gr.photo(B, far.id, 'x'), 400); assert.strictEqual(gr.photo(B, far.id, 'data:image/jpeg;base64,' + 'A'.repeat(17000)), 400);
assert.strictEqual(gr.photo(X, far.id, JPG), 403);                                                 // quem não é do grupo não manda
assert.deepStrictEqual(pic(A), { [B]: JPG });                                                      // membro vê a provisória
assert.strictEqual(pic(X), null);                                                                  // fora do grupo: nada
assert.deepStrictEqual(gr.mine(A).find((x) => x.id === far.id).mem.map((m) => m.ph), [0, 1]);     // 1 = provisória
assert.ok(JSON.stringify(gr.mine(A)).indexOf('data:image') < 0);                                   // a lista não carrega foto
// a foto do dia (tirada na hora, entrando no radar) passa na frente da provisória
assert.strictEqual(radar.on(B, { x: PX, y: PY, acc: 10, nick: 'Bia', thumb: JPG2, adult: true, r: 100, sg: SG }), 204);
assert.deepStrictEqual(pic(A)[B], JPG2);
assert.deepStrictEqual(gr.mine(A).find((x) => x.id === far.id).mem.map((m) => m.ph), [0, 2]);     // 2 = foto do dia
// ela refaz a foto: a nova vale na hora
const JPG3 = 'data:image/jpeg;base64,' + Buffer.from('foto-nova').toString('base64');
assert.strictEqual(radar.on(B, { x: PX, y: PY, acc: 10, nick: 'Bia', thumb: JPG3, adult: true, r: 100, sg: SG }), 204);
assert.strictEqual(pic(A)[B], JPG3);
// chegou o dia: a provisória deixa de valer e é apagada; no dia não se manda provisória
radar.off(B);
T += 3 * 86400_000 - 6 * 3600_000; gr.tick();                                                      // 6 h antes do horário
assert.deepStrictEqual(pic(A), {}); assert.deepStrictEqual(gr.mine(A).find((x) => x.id === far.id).mem.map((m) => m.ph), [0, 0]);   // provisória apagada
// no dia, a foto que ela manda ao abrir o app (sem nem estar no radar) já vale como foto do dia
assert.strictEqual(gr.photo(B, far.id, JPG2), 204);
assert.deepStrictEqual(pic(A), { [B]: JPG2 }); assert.deepStrictEqual(gr.mine(A).find((x) => x.id === far.id).mem.map((m) => m.ph), [0, 2]);
assert.strictEqual(gr.photo(X, far.id, JPG2), 403);
assert.strictEqual(gr.photo(B, far.id, JPG3), 204); assert.strictEqual(pic(A)[B], JPG3);                       // refez a foto: a nova vale
// e no radar, quem chegou aparece com a foto do dia só para o grupo
T += 5 * 3600_000;                                                                                  // 1 h antes: já na janela do radar
assert.strictEqual(put(A, 5, 0), 204);
assert.strictEqual(radar.on(B, { x: PX, y: PY, acc: 10, nick: 'Bia', thumb: JPG2, adult: true, r: 100, sg: SG }), 204);
const gb = near(A).find((o) => o.id === B); assert.ok(gb && gb.gr === far.id && gb.gth === JPG2 && !gb.th);
assert.ok(!near(X).some((o) => o.gth), 'fora do grupo ninguém recebe a foto');

console.log('grupos: todos os testes passaram');
