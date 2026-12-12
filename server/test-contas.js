'use strict';
const assert = require('assert');
const { createPlaces } = require('./places.js');
const { createAccounts } = require('./accounts.js');
const { cleanName } = require('./words.js');

// ---- nomes de lugar
for (const n of ['Bar do Zé', 'Casa Aurora', 'Praça XV', 'Bar 24h', 'Computador Bar', 'Bossa Nova', 'Viaduto Bar']) assert.ok(cleanName(n).ok, n);
assert.strictEqual(cleanName('Bar do Zé Pizzaria').why, 'palavras');              // 4 palavras (limite 3)
assert.ok(cleanName('Bar do Zé Pizzaria', 5).ok);                                 // o dono pode até 5
for (const n of ['Bar do Cuzão', 'put4ria', 'Ca ra lho', 'Hitler Bar', 'B U C E T A']) assert.ok(!cleanName(n, 5).ok, n);
assert.strictEqual(cleanName('meubar.com.br').why, 'contato');
assert.strictEqual(cleanName('Zap 11 99999 8888', 5).why, 'contato');
assert.strictEqual(cleanName('Bar <b>').why, 'caracteres');
assert.strictEqual(cleanName('A').why, 'curto');

// ---- lugares: ninguém renomeia, ninguém apaga
let T = 1e12; const now = () => T;
const pl = createPlaces({ quiet: true, now, adminKey: 'x'.repeat(20) });
const ac = createAccounts({ now, places: pl }); pl.setRadius((x) => ac.radiusOf(x));
const LAT = -23.55, LNG = -46.63;
assert.strictEqual(pl.reg('aaaaaaaa', 'abcdef012345', LAT, LNG, 'Bar Teste'), 204);
assert.strictEqual(pl.reg('bbbbbbbb', 'abcdef012345', LAT, LNG, 'Outro Nome'), 204);
assert.strictEqual(pl.get('abcdef012345').n, 'Bar Teste');                         // quem passa por aqui não renomeia

// ---- cadastro e entrada
assert.strictEqual(ac.register({ email: 'x', user: 'ana', pass: '12345678' }).err, 'email');
assert.strictEqual(ac.register({ email: 'a@b.com', user: 'A!', pass: '12345678' }).err, 'usuario');
assert.strictEqual(ac.register({ email: 'a@b.com', user: 'ana', pass: '123' }).err, 'senha');
const r1 = ac.register({ email: 'ana@bar.com', user: 'ana', pass: 'segredo123' }); assert.ok(r1.token);
assert.strictEqual(ac.register({ email: 'ANA@bar.com', user: 'outra', pass: 'segredo123' }).err, 'existe');
assert.strictEqual(ac.register({ email: 'o@bar.com', user: 'ana', pass: 'segredo123' }).err, 'existe');
assert.strictEqual(ac.userOf(r1.token).user, 'ana'); assert.strictEqual(ac.userOf('lixo'), null);
assert.ok(ac.login('ana@bar.com', 'segredo123').token && ac.login('ANA', 'segredo123').token);
for (let i = 0; i < 5; i++) assert.strictEqual(ac.login('ana', 'errada' + i).err, i < 5 ? 'dados' : 'espere');
assert.strictEqual(ac.login('ana', 'segredo123').err, 'espere');                  // 5 erros: espera 10 min
T += 11 * 60_000; assert.ok(ac.login('ana', 'segredo123').token);
const ana = ac.userOf(r1.token);

// ---- reivindicar: sem conferência não edita
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar Novo', NaN, NaN).code, 403);
assert.strictEqual(ac.claimPlace(ana, 'abcdef012345', '123').code || ac.claimPlace(ana, 'abcdef012345', '123'), 400);   // contato curto
assert.strictEqual(ac.claimPlace(ana, 'abcdef012345', '(11) 99999-0000'), 204);
assert.strictEqual(ac.claimPlace(ana, 'abcdef012345', '(11) 99999-0000'), 409);
const cid = ac.adminView().claims[0].cid; assert.ok(ac.approveClaim(cid));
assert.deepStrictEqual(ac.placeIds(ana), ['abcdef012345']);
assert.ok(pl.list(LAT, LNG, 1).find((o) => o.id === 'abcdef012345').cred);
// ---- corrigir nome e posição: só depois do pagamento do plano
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar Teste Oficial da Ana', LAT + 0.0001, LNG).code, 402);
// ---- plano e marca
assert.strictEqual(ac.setBrand(ana, 'abcdef012345', '#ff00aa').code, 402);        // sem plano
assert.strictEqual(ac.choosePlan(ana, 'abcdef012345', 'marca'), 204);
assert.strictEqual(ac.sub('abcdef012345').st, 'aguardando');
assert.strictEqual(ac.adminView().pagar.length, 1);
assert.ok(ac.markPaid('abcdef012345', 'marca', 30)); assert.strictEqual(ac.sub('abcdef012345').st, 'ativo');
// ---- pago: agora o nome e a posição podem ser corrigidos
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar do Cuzão', NaN, NaN).why, 'impropria');
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar Teste Oficial da Ana', LAT + 0.0001, LNG).code, 204);
assert.strictEqual(pl.get('abcdef012345').n, 'Bar Teste Oficial da Ana');
assert.strictEqual(ac.setBrand(ana, 'abcdef012345', 'vermelho').code, 400);
const PNG = 'data:image/png;base64,' + Buffer.concat([Buffer.from('89504e47', 'hex'), Buffer.alloc(40)]).toString('base64');
assert.strictEqual(ac.setBrand(ana, 'abcdef012345', '#FF00AA', PNG).code, 204);
assert.strictEqual(ac.setBrand(ana, 'abcdef012345', null, 'data:image/png;base64,AAAA').code, 400);        // não é PNG de verdade
assert.strictEqual(ac.setBrand(ana, 'abcdef012345', null, 'data:image/svg+xml;base64,PHN2Zz4=').code, 400); // SVG não
assert.deepStrictEqual(ac.brandOf('abcdef012345'), { col: '#ff00aa' });            // logo ainda não aprovada
assert.strictEqual(ac.logo('abcdef012345'), null);
assert.ok(ac.approveLogo('abcdef012345', true)); assert.deepStrictEqual(ac.brandOf('abcdef012345'), { col: '#ff00aa', lg: 1 });
assert.ok(ac.logo('abcdef012345').buf.length > 10);
// ---- vencimento: tolerância de 3 dias, depois some a marca
T += 31 * 86400_000; assert.strictEqual(ac.sub('abcdef012345').st, 'tolerancia'); assert.ok(ac.brandOf('abcdef012345'));
T += 3 * 86400_000; assert.strictEqual(ac.sub('abcdef012345').st, 'vencido'); assert.strictEqual(ac.brandOf('abcdef012345'), null); assert.strictEqual(ac.logo('abcdef012345'), null);
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar da Ana', NaN, NaN).code, 402);   // plano vencido: edição travada
assert.ok(ac.markPaid('abcdef012345', 'marca', 30)); assert.ok(ac.brandOf('abcdef012345'));   // pagou de novo: volta tudo
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar da Ana', NaN, NaN).code, 204);
// ---- gerente
assert.strictEqual(ac.addStaff(ana, { user: 'gerente1', pass: 'curta' }).err, 'senha');
assert.ok(ac.addStaff(ana, { user: 'gerente1', pass: 'gerente123' }).ok);
const g = ac.userOf(ac.login('gerente1', 'gerente123').token); assert.strictEqual(g.role, 'gerente');
assert.deepStrictEqual(ac.placeIds(g), ['abcdef012345']);
assert.strictEqual(ac.edit(g, 'abcdef012345', 'Casa da Ana', NaN, NaN).code, 204);
assert.strictEqual(ac.choosePlan(g, 'abcdef012345', 'completo'), 403);             // gerente não escolhe plano
assert.strictEqual(ac.addStaff(g, { user: 'g2', pass: 'gerente123' }).err, 'permissao');
assert.strictEqual(ac.claimPlace(g, 'abcdef012345', '(11) 99999-0000'), 403);
assert.ok(ac.removeStaff(ana, 'gerente1')); assert.strictEqual(ac.login('gerente1', 'gerente123').err, 'dados');
// ---- outro dono não mexe
const bob = ac.userOf(ac.register({ email: 'bob@x.com', user: 'bob', pass: 'segredo123' }).token);
assert.strictEqual(ac.edit(bob, 'abcdef012345', 'Roubado', NaN, NaN).code, 403);
assert.strictEqual(ac.claimPlace(bob, 'abcdef012345', '(11) 98888-0000'), 409);    // já tem dono
// ---- o dono cadastra o próprio lugar
const nv = ac.addPlace(bob, 'Clube do Bob', LAT + 0.01, LNG, '12.345.678/0001-90'); assert.strictEqual(nv.code, 200);
assert.strictEqual(ac.addPlace(bob, 'Clube do Bob', LAT + 0.01, LNG, '12.345.678/0001-90').code, 409);   // já tem lugar ali
assert.strictEqual(ac.addPlace(bob, 'Puta Bar', LAT + 0.02, LNG, '12.345.678/0001-90').code, 400);
assert.ok(ac.search('clube').some((o) => o.id === nv.id && !o.livre));

// ---- tamanho por plano: sem plano 10 m; Presença 20; Marca 20/30; Completo 20 a 50
{
  const id = 'abcdef012345'; const P = pl.get(id);
  assert.strictEqual(ac.radiusOf(pl.get(nv.id)), 10);                                 // ainda sem plano
  assert.strictEqual(ac.radiusOf(P), 20); assert.strictEqual(ac.tierOf(P), 2);         // Marca ativo: 20 por padrão, faixa com marca
  assert.strictEqual(ac.setRad(ana, id, 40), 400);                                    // Marca não tem 40
  assert.strictEqual(ac.setRad(ana, id, 30), 204); assert.strictEqual(ac.radiusOf(P), 30);
  assert.strictEqual(pl.list(LAT, LNG, 5).find((o) => o.id === id).r, 30);
  ac.markPaid(id, 'completo', 30); assert.strictEqual(ac.setRad(ana, id, 50), 204); assert.strictEqual(ac.radiusOf(P), 50);
  T += 70 * 86400_000; assert.strictEqual(ac.radiusOf(P), 10); assert.strictEqual(ac.tierOf(P), 0);   // venceu: volta a 10 m e branco
  // entrar: até 20 m da borda do círculo
  const near = (m) => ({ x: P.lat + m / 111320, y: P.lng, g: '1', acc: '10' });
  assert.strictEqual(pl.here('cccccccc', id, 'in', near(29)), 204); pl.here('cccccccc', id, 'out', near(29));
  assert.strictEqual(pl.here('cccccccc', id, 'in', near(35)), 409);
}
// ---- festa única: com período, só aparece paga, quem vai é só um número
{
  const T0 = T; const from = T0 + 2 * 86400_000, until = from + 8 * 3600_000;
  assert.strictEqual(ac.addPlace(bob, 'Festa Neon', LAT + 0.03, LNG, '(11) 97777-0000', { from, until: from + 8 * 86400_000 }).why, 'periodo');   // mais de 7 dias
  const f = ac.addPlace(bob, 'Festa Neon', LAT + 0.03, LNG, '(11) 97777-0000', { from, until }); assert.strictEqual(f.code, 200);
  const F = pl.get(f.id); assert.ok(F.party && F.ev.from === from);
  assert.ok(!ac.visible(F));                                                          // sem pagar, não aparece
  const c2 = ac.adminView().claims.find((c) => c.id === f.id && c.st === 'novo'); ac.approveClaim(c2.cid);
  assert.strictEqual(ac.sub(f.id).want, 'festa'); assert.ok(ac.markPaid(f.id, 'festa'));
  assert.ok(!ac.visible(F));                                                          // básica: só 1 dia antes
  T = from - 20 * 3600_000; assert.ok(ac.visible(F)); assert.strictEqual(ac.sub(f.id).until, until + 6 * 3600_000);
  assert.strictEqual(ac.setRad(bob, f.id, 50), 204); assert.strictEqual(ac.radiusOf(F), 50);
  for (const q of ['d1000000', 'd2000000', 'd3000000']) assert.strictEqual(pl.rsvp(q, f.id, true), 204);
  pl.rsvp('d1000000', f.id, true); pl.rsvp('d3000000', f.id, false);
  const lf = pl.list(LAT + 0.03, LNG, 1).find((o) => o.id === f.id); assert.strictEqual(lf.vao, 2); assert.deepStrictEqual(lf.ev, { from, until });
  assert.ok(!JSON.stringify(lf).includes('d1000000'));
  T = until + 7 * 3600_000; assert.ok(!ac.visible(F)); assert.strictEqual(pl.rsvp('d4000000', f.id, true), 410);   // acabou
  // festa num lugar que já existe (o do Bob): escolhe o plano com o período
  const c3 = ac.adminView().claims.find((c) => c.id === nv.id && c.st === 'novo'); if (c3) ac.approveClaim(c3.cid);
  assert.strictEqual(ac.choosePlan(bob, nv.id, 'festa'), 400);                       // sem período
  assert.strictEqual(ac.choosePlan(bob, nv.id, 'festa', { from: T + 3600_000, until: T + 5 * 3600_000 }), 204);
  assert.ok(pl.get(nv.id).ev); assert.ok(ac.visible(pl.get(nv.id)));                // lugar normal continua aparecendo
}
// ---- planos de festa: básica (1 dia), vários dias, destaque (aparece até 15 dias antes, logo sólida)
{
  const D = 86400_000, from = T + 10 * D;
  assert.strictEqual(ac.addPlace(bob, 'Baile Longo', LAT + 0.05, LNG, '(11) 97777-0000', { from, until: from + 2 * D }).why, 'periodo');   // básica: 1 dia só
  const lg = ac.addPlace(bob, 'Baile Longo', LAT + 0.05, LNG, '(11) 97777-0000', { from, until: from + 2 * D, plan: 'festa_longa' }); assert.strictEqual(lg.code, 200);
  assert.strictEqual(ac.addPlace(bob, 'Baile Gordo', LAT + 0.05, LNG, '(11) 97777-0000', { from, until: from + 8 * D, plan: 'festa_longa' }).why, 'periodo');
  assert.strictEqual(ac.addPlace(bob, 'Baile Ruim', LAT + 0.05, LNG, '(11) 97777-0000', { from, until: from + D, plan: 'presenca' }).why, 'periodo');
  assert.strictEqual(ac.addPlace(bob, 'Baile X', LAT + 0.05, LNG, '(11) 97777-0000', { from, until: from + D, link: 'javascript:alert(1)' }).why, 'link');
  const ds = ac.addPlace(bob, 'Baile Destaque', LAT + 0.06, LNG, '(11) 97777-0000', { from, until: from + D, plan: 'festa_destaque', info: 'Open bar até 1h.  DJ  convidado', link: 'ingressos.exemplo.com/baile?x=1' });
  assert.strictEqual(ds.code, 200);
  const L = pl.get(lg.id), S = pl.get(ds.id);
  assert.deepStrictEqual([S.ev.info, S.ev.link], ['Open bar até 1h. DJ convidado', 'https://ingressos.exemplo.com/baile?x=1']);
  for (const id of [lg.id, ds.id]) { const c = ac.adminView().claims.find((x) => x.id === id && x.st === 'novo'); ac.approveClaim(c.cid); }
  assert.strictEqual(ac.sub(lg.id).want, 'festa_longa'); assert.strictEqual(ac.sub(ds.id).want, 'festa_destaque');
  ac.markPaid(lg.id, 'festa_longa'); ac.markPaid(ds.id, 'festa_destaque');
  assert.ok(!ac.visible(L)); assert.ok(ac.visible(S));                                // 10 dias antes: só a destaque aparece
  assert.deepStrictEqual(ac.looks(S), { hl: 1, ls: 1 }); assert.strictEqual(ac.looks(L), null);
  // detalhes e link de ingresso: dono edita; outro não; palavrão e link ruim barrados
  assert.strictEqual(ac.setEventInfo(bob, lg.id, 'Três dias de forró', 'https://sympla.com.br/x').code, 204);
  assert.deepStrictEqual([L.ev.info, L.ev.link], ['Três dias de forró', 'https://sympla.com.br/x']);
  assert.strictEqual(ac.setEventInfo(ana, lg.id, 'oi', '').code, 403);
  assert.strictEqual(ac.setEventInfo(bob, lg.id, 'vem porra', '').why, 'impropria');
  assert.strictEqual(ac.setEventInfo(bob, lg.id, '', 'http://inseguro.com').why, 'link');
  assert.strictEqual(ac.setEventInfo(bob, lg.id, 'x'.repeat(281), '').why, 'info_longa');
  assert.strictEqual(ac.setEventInfo(bob, lg.id, '', '').code, 204); assert.ok(!('info' in L.ev) && !('link' in L.ev));
  T = from - 20 * 3600_000; assert.ok(ac.visible(L));                                  // vários dias: também 1 dia antes
  const pid = ac.placeIds(bob).find((id) => !pl.get(id).party); ac.markPaid(pid, 'destaque');
  assert.deepStrictEqual(ac.looks(pl.get(pid)), { hl: 1 });                           // lugar destaque: brilha, mas a logo não fica sólida
  assert.ok(ac.PLANS.find((p) => p.id === 'destaque').preco > ac.PLANS.find((p) => p.id === 'completo').preco);
}
// ---- "vou pra lá": vale 1 h
pl.here('eeeeeeee', 'abcdef012345', 'going', {}); assert.strictEqual(pl.going('eeeeeeee'), 'abcdef012345');
T += 61 * 60_000; assert.strictEqual(pl.going('eeeeeeee'), null);

console.log('contas e nomes: todos os testes passaram');
