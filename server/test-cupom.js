'use strict';
// Cupom de 100% de desconto, uso único: criação pelo dono do app, resgate pelo dono do lugar (aprovado ou pedido pendente).
const assert = require('assert');
const { createPlaces } = require('./places.js');
const { createAccounts } = require('./accounts.js');
let T = 1e12; const now = () => T;
const pl = createPlaces({ quiet: true, now, adminKey: 'x'.repeat(20) });
const ac = createAccounts({ now, places: pl }); pl.setRadius((x) => ac.radiusOf(x));
const LAT = -23.55, LNG = -46.63;
assert.strictEqual(pl.reg('aaaaaaaa', 'abcdef012345', LAT, LNG, 'Bar Teste'), 204);
assert.strictEqual(pl.reg('aaaaaaaa', 'abcdef012346', LAT + 0.01, LNG, 'Outro Bar'), 204);
const ana = ac.userOf(ac.register({ email: 'ana@bar.com', user: 'ana', pass: 'segredo123' }).token);
const bob = ac.userOf(ac.register({ email: 'bob@bar.com', user: 'bob', pass: 'segredo123' }).token);

// criação
assert.strictEqual(ac.newCoupon({ plan: 'inexistente' }).code, 400);
const c1 = ac.newCoupon({ plan: 'marca', days: 45, note: 'Parceria Bar do Zé' }); assert.strictEqual(c1.code, 200);
assert.ok(/^EO-[A-HJKMNP-Z2-9]{8}$/.test(c1.cupom));
const c2 = ac.newCoupon({ days: 30 }).cupom, c3 = ac.newCoupon({ validDays: 1 }).cupom, c4 = ac.newCoupon({}).cupom;
assert.strictEqual(ac.adminView().cupons.length, 4); assert.strictEqual(ac.adminView().planos.length > 3, true);

// pedido pendente: o cupom fica reservado e o plano vale quando o dono do app aprovar
assert.strictEqual(ac.redeem(ana, 'abcdef012345', c1.cupom), 403);                    // lugar sem pedido nem dono
assert.strictEqual(ac.claimPlace(ana, 'abcdef012345', '(11) 99999-0000'), 204);
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar Novo', NaN, NaN).code, 403);       // ainda não aprovado
assert.strictEqual(ac.redeem(ana, 'abcdef012345', c1.cupom.toLowerCase().replace('EO-', 'eo ')), 204);   // aceita minúsculas e espaços
assert.strictEqual(ac.redeem(ana, 'abcdef012345', c1.cupom), 409);                      // uso único
assert.strictEqual(ac.sub('abcdef012345').st, 'sem plano');
assert.ok(ac.approveClaim(ac.adminView().claims[0].cid));
const s1 = ac.sub('abcdef012345'); assert.strictEqual(s1.st, 'ativo'); assert.strictEqual(s1.plan, 'marca'); assert.strictEqual(Math.round((s1.until - T) / 86400_000), 45);
assert.strictEqual(ac.edit(ana, 'abcdef012345', 'Bar Cupom Oficial', NaN, NaN).code, 204);   // pago (por cupom): edição liberada
const used = ac.adminView().cupons.find((c) => c.code === c1.cupom).used; assert.strictEqual(used.user, 'ana');

// lugar já aprovado: vale na hora; sem plano fixo, usa o plano escolhido (ou o básico)
assert.strictEqual(ac.claimPlace(bob, 'abcdef012346', '(11) 98888-0000'), 204);
assert.ok(ac.approveClaim(ac.adminView().claims.find((c) => c.id === 'abcdef012346').cid));
assert.strictEqual(ac.choosePlan(bob, 'abcdef012346', 'completo'), 204);
assert.strictEqual(ac.redeem(bob, 'abcdef012346', c2), 204);
assert.strictEqual(ac.sub('abcdef012346').plan, 'completo'); assert.strictEqual(ac.sub('abcdef012346').st, 'ativo');
assert.strictEqual(ac.redeem(ana, 'abcdef012346', c4), 403);                              // não é lugar dela
T += 2 * 86400_000; assert.strictEqual(ac.redeem(bob, 'abcdef012346', c3), 410);        // cupom vencido
// código errado 5 vezes: espera 10 min
for (let i = 0; i < 5; i++) assert.strictEqual(ac.redeem(bob, 'abcdef012346', 'EO-ERRADO' + i), 404);
assert.strictEqual(ac.redeem(bob, 'abcdef012346', c4), 429);
T += 11 * 60_000; assert.strictEqual(ac.redeem(bob, 'abcdef012346', c4), 204);          // sem plano fixo e com plano em vigor: soma dias
// gerente não resgata; cancelar só o que não foi usado
const c5 = ac.newCoupon({}).cupom; assert.strictEqual(ac.cancelCoupon(c1.cupom), false); assert.strictEqual(ac.cancelCoupon(c5), true); assert.strictEqual(ac.redeem(bob, 'abcdef012346', c5), 404);
// liberação sob pedido, com 100% de desconto, pelo dono do app
assert.strictEqual(pl.reg('aaaaaaaa', 'abcdef012347', LAT + 0.02, LNG, 'Bar Gratis'), 204);
assert.strictEqual(ac.claimPlace(ana, 'abcdef012347', '(11) 97777-0000'), 204);
const cg = ac.adminView().claims.find((c) => c.id === 'abcdef012347' && c.st === 'novo').cid;
assert.strictEqual(ac.approveClaim(cg, { plan: 'festa', days: 10 }).code, 400);           // festa exige data cadastrada: nada muda
assert.strictEqual(ac.adminView().claims.find((c) => c.cid === cg).st, 'novo');
assert.strictEqual(ac.approveClaim(cg, { plan: 'completo', days: 20 }).free, 1);
const sg = ac.sub('abcdef012347'); assert.strictEqual(sg.st, 'ativo'); assert.strictEqual(sg.plan, 'completo'); assert.strictEqual(Math.round((sg.until - T) / 86400_000), 20);
assert.strictEqual(ac.edit(ana, 'abcdef012347', 'Bar Gratis 2', NaN, NaN).code, 204);
assert.strictEqual(ac.adminView().ativos.find((x) => x.id === 'abcdef012347').free, 1);
// festa a 50 dias: 30 dias de divulgação não abre, 60 abre; conforme configuração do dono do app
const fr = T + 50 * 86400_000; assert.strictEqual(pl.setEvent('abcdef012347', fr, fr + 86400_000), 204);
assert.strictEqual(ac.evOpen(pl.get('abcdef012347')), false);
assert.strictEqual(ac.setAntes('abcdef012347', 120), false);                                   // só 15, 30, 45 ou 60
assert.strictEqual(ac.setAntes('abcdef012347', 60), true); assert.strictEqual(ac.adminView().ativos.find((x) => x.id === 'abcdef012347').antes, 60);
assert.strictEqual(ac.setAntes('abcdef012347', 30), true); assert.strictEqual(ac.evOpen(pl.get('abcdef012347')), false); assert.strictEqual(ac.setAntes('abcdef012347', 60), true);
assert.strictEqual(ac.evOpen(pl.get('abcdef012347')), true);
assert.strictEqual(ac.setAntes('abcdef012347', 0), true); assert.strictEqual(ac.evOpen(pl.get('abcdef012347')), false);                              // volta ao padrão
console.log('cupom: todos os testes passaram');
