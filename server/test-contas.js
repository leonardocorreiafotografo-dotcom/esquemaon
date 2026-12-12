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
const ac = createAccounts({ now, places: pl });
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
// ---- corrigir nome e posição
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar do Cuzão', NaN, NaN).why, 'impropria');
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar Teste Oficial da Ana', LAT + 0.0001, LNG).code, 204);
assert.strictEqual(pl.get('abcdef012345').n, 'Bar Teste Oficial da Ana');
// ---- plano e marca
assert.strictEqual(ac.setBrand(ana, 'abcdef012345', '#ff00aa').code, 402);        // sem plano
assert.strictEqual(ac.choosePlan(ana, 'abcdef012345', 'marca'), 204);
assert.strictEqual(ac.sub('abcdef012345').st, 'aguardando');
assert.strictEqual(ac.adminView().pagar.length, 1);
assert.ok(ac.markPaid('abcdef012345', 'marca', 30)); assert.strictEqual(ac.sub('abcdef012345').st, 'ativo');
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
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar da Ana', NaN, NaN).code, 204);   // corrigir nome continua valendo
assert.ok(ac.markPaid('abcdef012345', 'marca', 30)); assert.ok(ac.brandOf('abcdef012345'));   // pagou de novo: volta tudo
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

console.log('contas e nomes: todos os testes passaram');
