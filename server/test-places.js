'use strict';
/* Testes das regras de lugares e presença (relógio falso, sem rede). Rode: node test-places.js */
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { createPlaces, cellId } = require('./places.js');

let T = Date.UTC(2026, 11, 12, 1, 0, 0);       // sábado 22h em Florianópolis
const now = () => T;
const LAT = -27.6, LNG = -48.5;
const P = (i) => (0x10000000 + i).toString(16);   // apelidos de 8 hex
const near = (m, dir = 0) => ({ x: (LAT + (dir === 0 ? m / 111320 : 0)).toFixed(6), y: (LNG + (dir === 1 ? m / 98600 : 0)).toFixed(6), g: '1', acc: '15' });

function fresh(dataDir) { return createPlaces({ now, dataDir, quiet: true }); }
function inside(pl, id, who, all, m = 10) {
  // cada um manda a posição e os apelidos que o Bluetooth está vendo (os outros do grupo)
  for (const p of who) assert.strictEqual(pl.here(p, id, 'in', { ...near(m) }), 204);
}
const find = (l, id) => l.find((x) => x.id === id);

// 1. casa: faixas de contagem e confirmação por Bluetooth
{
  const pl = fresh(null); const id = 'abcdef012345';
  assert.strictEqual(pl.reg(P(0), id, LAT, LNG, 'Bar Teste'), 204);
  // 3 pessoas só com GPS, sem nenhum Bluetooth: não contam
  for (let i = 1; i <= 3; i++) assert.strictEqual(pl.here(P(i), id, 'in', { ...near(20) }), 204);
  let l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, id).lvl, 0); assert.strictEqual(find(l, id).in, undefined);
  // 3 confirmadas: ainda "sem número"
  inside(pl, id, [P(1), P(2), P(3)], [P(1), P(2), P(3)]);
  l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, id).lvl, 0);
  // 4 a 9: "Poucas pessoas ainda", sem números
  const g = [1, 2, 3, 4, 5].map(P); inside(pl, id, g, g);
  l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, id).lvl, 1); assert.ok(!('in' in find(l, id)));
  // 10 ou mais: número
  const g10 = Array.from({ length: 10 }, (_, i) => P(i + 1)); inside(pl, id, g10, g10);
  l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, id).lvl, 2); assert.strictEqual(find(l, id).in, 10);
  assert.ok(!JSON.stringify(l).includes(P(1)));                         // nunca sai apelido
  // longe do centro: não entra (raio de 100 m)
  assert.strictEqual(pl.here(P(50), id, 'in', { ...near(130) }), 409);
  // para entrar: dentro do círculo (raio-base 10 m sem plano) ou a até 20 m da borda
  assert.strictEqual(pl.here(P(51), id, 'in', near(30)), 204);            // 20 m da borda norte
  assert.strictEqual(pl.here(P(51), id, 'out', near(30)), 204);
  assert.strictEqual(pl.here(P(52), id, 'in', near(40)), 409);            // 30 m da borda: longe demais
  assert.strictEqual(pl.here(P(52), id, 'in', near(28, 1)), 204);         // 18 m da borda leste
  assert.strictEqual(pl.here(P(52), id, 'out', near(28, 1)), 204);
  assert.strictEqual(pl.list(LAT, LNG, 5).find((o) => o.id === id).r, 10);   // raio-base sem plano
  // um saiu andando para 200 m: deixa de contar
  assert.strictEqual(pl.here(P(10), id, 'in', near(200)), 409);           // GPS agora a 200 m: some na próxima contagem
  l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, id).in, undefined); assert.strictEqual(find(l, id).lvl, 1);
  // quem está indo soma na faixa
  for (let i = 60; i < 62; i++) pl.here(P(i), id, 'going', {});
  l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, id).lvl, 2);
  // presença vence: 5 min sem sinal, sai
  T += 5 * 60_000; l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, id).lvl, 0);
}

// 2. GPS ruim (precisão pior que 60 m) ou sem leitura de GPS não conta
{
  const pl = fresh(null);
  const la = LAT.toFixed(3), lo = LNG.toFixed(3), cid = cellId(la, lo);
  for (let i = 1; i <= 3; i++) pl.here(P(i), cid, 'in', { ...near(i * 5), acc: '200', la, lo });   // precisão ruim
  for (let i = 4; i <= 6; i++) pl.here(P(i), cid, 'in', { ...near(i * 5), g: '0', la, lo });       // posição sem GPS
  assert.strictEqual(pl.list(LAT, LNG, 5).length, 0);
}

// 3. área sem local: junta quem está a até 100 m; menos de 4 não aparece
{
  const pl = fresh(null);
  const la = LAT.toFixed(3), lo = LNG.toFixed(3), cid = cellId(la, lo);
  const g = [1, 2, 3].map(P);
  for (const p of g) pl.here(p, cid, 'in', { ...near(30), la, lo });
  assert.strictEqual(pl.list(LAT, LNG, 5).length, 0);                    // 3 pessoas: invisível
  const g5 = [1, 2, 3, 4, 5].map(P);
  g5.forEach((p, i) => pl.here(p, cid, 'in', { ...near(i * 15), la, lo }));
  let l = pl.list(LAT, LNG, 5); assert.strictEqual(l.length, 1); assert.strictEqual(l[0].k, 'a'); assert.strictEqual(l[0].lvl, 1);
  // um grupo longe (2 km) não se mistura
  const far = [7, 8, 9, 10].map(P);
  far.forEach((p) => pl.here(p, cid, 'in', { x: (LAT + 0.02).toFixed(6), y: LNG.toFixed(6), g: '1', acc: '15', la, lo }));
  l = pl.list(LAT, LNG, 5); assert.strictEqual(l.length, 2);
  // id falso de célula
  assert.strictEqual(pl.here(P(20), 'aaaaaaaaaaaa', 'going', { la, lo }), 400);
}

// 4. ponto avulso: entrada direta; fica fixo quando 2 outras pessoas entram; não nasce em cima de outro
{
  const pl = fresh(null);
  const r = pl.spot(P(1), LAT, LNG, 'Praça', LAT, LNG); assert.strictEqual(r.code, 200);
  assert.strictEqual(pl.spot(P(2), LAT + 0.0002, LNG, 'Outra', LAT + 0.0002, LNG).code, 409);     // a 22 m de outro lugar
  let l = pl.list(LAT, LNG, 5); assert.strictEqual(find(l, r.id).fx, false); assert.strictEqual(find(l, r.id).k, 's');
  pl.here(P(1), r.id, 'in', { ...near(5) });                      // quem criou não conta para fixar
  pl.here(P(2), r.id, 'in', { ...near(5) });
  assert.strictEqual(find(pl.list(LAT, LNG, 5), r.id).fx, false);
  pl.here(P(3), r.id, 'in', { ...near(5) });
  assert.strictEqual(find(pl.list(LAT, LNG, 5), r.id).fx, true);
  // não fixo some depois de 6 h parado
  const r2 = pl.spot(P(9), LAT + 0.05, LNG, 'Esquina', LAT + 0.05, LNG); T += 7 * 3600_000;
  l = pl.list(LAT, LNG, 20); assert.ok(!find(l, r2.id)); assert.ok(find(l, r.id));
}

// 4b. criar lugar só a até 50 m do ponto; nasce com retângulo; bolinhas públicas e privadas viram só um percentual
{
  const pl = fresh(null);
  assert.strictEqual(pl.spot(P(1), LAT + 0.001, LNG, 'Longe', LAT, LNG).code, 403);          // ~111 m do ponto
  assert.strictEqual(pl.spot(P(1), LAT + 0.0003, LNG, 'Perto', LAT, LNG).code, 200);         // ~33 m
  assert.strictEqual(pl.spot(P(1), LAT + 0.01, LNG, 'Sem posição', NaN, NaN).code, 400);
  const id = '0123456789ab';
  pl.reg(P(0), id, LAT + 0.01, LNG, 'Balada');
  const g = Array.from({ length: 10 }, (_, i) => P(200 + i));
  g.forEach((p, i) => pl.here(p, id, 'in', { x: (LAT + 0.01).toFixed(6), y: LNG.toFixed(6), g: '1', acc: '15', v: i < 3 ? '1' : '0' }));
  const o = find(pl.list(LAT, LNG, 5), id);
  assert.strictEqual(o.lvl, 2); assert.strictEqual(o.pg, 30);                                  // 3 de 10 públicos
  assert.ok(o.w >= 8 && o.h >= 8);
  assert.ok(!JSON.stringify(o).includes(P(200)));                                              // nunca quem é quem
  const sp = find(pl.list(LAT, LNG, 5), pl.list(LAT, LNG, 5).find((x) => x.n === 'Perto').id); assert.strictEqual(sp.w, 24); assert.strictEqual(sp.h, 16);
}

// 4c. PWA: validação só pelo GPS (g=1, precisão até 60 m), sem Bluetooth; GPS ruim ou longe não conta
{
  const pl = fresh(null); const id = '0123456789ab'; pl.reg(P(0), id, LAT, LNG, 'Casa');
  const g = (p, extra = {}) => pl.here(p, id, 'in', { x: LAT.toFixed(6), y: LNG.toFixed(6), g: '1', acc: '12', ...extra });
  assert.strictEqual(g(P(50)), 204); assert.strictEqual(g(P(51), { acc: '90' }), 204);          // acc 90: não vale como GPS
  assert.strictEqual(g(P(52), { g: '0' }), 204);                                                // sem g: precisa de Bluetooth
  assert.strictEqual(g(P(53), { x: (LAT + 0.01).toFixed(6) }), 409);                           // longe (~1 km): nem entra
  const o = find(pl.list(LAT, LNG, 5), id);
  assert.strictEqual(o.lvl, 0);                                                                 // só 1 confirmado: sem número
  [60, 61, 62].forEach((i) => g(P(i)));
  assert.strictEqual(find(pl.list(LAT, LNG, 5), id).lvl, 1);                                    // 4 confirmados por GPS: "Poucas pessoas ainda"
}

// 5. ondas: só proporção (0 a 1), sem quantidades
{
  T = Date.UTC(2026, 11, 12, 1, 0, 0);                                       // sexta-feira, 22h em Florianópolis
  const pl = fresh(null); const id = '0123456789ab';
  pl.reg(P(0), id, LAT, LNG, 'Clube');
  const hourly = [[22, 4], [23, 10], [0, 6]];
  for (const [, n] of hourly) {
    const g = Array.from({ length: n }, (_, i) => P(100 + i));
    inside(pl, id, g, g); pl._sample(); T += 3600_000;
  }
  const w = pl.wave(id, 5);                                                  // sexta
  assert.strictEqual(w.length, 24); assert.ok(w.every((v) => v >= 0 && v <= 1));
  assert.strictEqual(w[23], 1); assert.strictEqual(w[22], 0.4);
}

// 6. dono/gerente: pedido, aprovação, painel e nome protegido
{
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'eo-'));
  const pl = fresh(dir); const id = 'a1b2c3d4e5f6';
  pl.reg(P(0), id, LAT, LNG, 'Bar do Zé');
  assert.strictEqual(pl.claim(P(5), id, 'Zé', ''), 400);                     // precisa de contato
  assert.strictEqual(pl.claim(P(5), id, 'Zé', '48 99999-0000'), 204);
  assert.ok(!pl.isAdmin('errada')); assert.ok(pl.isAdmin(pl.adminKey()));
  const c = pl.claims()[0]; const ok = pl.approve(c.cid);
  assert.strictEqual(ok.id, id); assert.ok(pl.managerOk(id, ok.code)); assert.ok(!pl.managerOk(id, 'x'));
  assert.strictEqual(pl.claim(P(6), id, 'Outro', '1'), 409);                // já tem dono
  pl.reg(P(7), id, LAT + 1, LNG, 'Nome falso');                              // sem código não muda nada
  assert.strictEqual(pl.get(id).n, 'Bar do Zé');
  const g = [1, 2, 3, 4].map(P); inside(pl, id, g, g);
  const st = pl.stats(id); assert.strictEqual(st.agora, 4); assert.strictEqual(st.dias.length, 7);
  // tamanho e giro do retângulo (gerente): limites, publicação e sem invadir outro lugar credenciado
  assert.strictEqual(pl.shape(id, 60, 30, 30), 204);
  const li = pl.list(LAT, LNG, 1).find((o) => o.id === id); assert.ok(li.w === 60 && li.h === 30 && li.a === 30);
  assert.strictEqual(pl.shape(id, 'x', 30, 0), 400); assert.strictEqual(pl.shape('000000000000', 10, 10, 0), 404);
  assert.strictEqual(pl.shape(id, 500, 2, 0), 204); const lj = pl.list(LAT, LNG, 1).find((o) => o.id === id); assert.ok(lj.w === 200 && lj.h === 8);
  const id2 = 'f6e5d4c3b2a1'; pl.reg(P(8), id2, LAT, LNG + 0.00030, 'Vizinho');   // ~28 m a leste
  pl.claim(P(9), id2, 'Vizinha', '48 98888-0000'); pl.approve(pl.claims().find((c) => c.id === id2).cid);
  assert.strictEqual(pl.shape(id, 40, 28, 0), 409);                              // 40 m de largura invade o vizinho (40 m, a 28 m)
  assert.strictEqual(pl.shape(id, 14, 28, 0), 204);                              // 14 m cabe
  pl.save();
  // reinício do servidor: o lugar credenciado e a chave continuam; pessoas não
  const pl2 = fresh(dir);
  assert.ok(pl2.managerOk(id, ok.code)); assert.strictEqual(pl2.adminKey(), pl.adminKey());
  assert.strictEqual(pl2.stats(id).agora, 0);
  const raw = fs.readFileSync(path.join(dir, 'places.json'), 'utf8');
  assert.ok(!raw.includes(P(1)) && !raw.includes(ok.code));                 // nem apelidos nem o código em texto
  assert.ok(!raw.includes(pl.adminKey()));                                     // a chave do painel não fica no places.json
  const kf = path.join(dir, 'admin.key');
  assert.strictEqual(fs.readFileSync(kf, 'utf8').trim(), pl.adminKey());      // fica num arquivo próprio
  if (process.platform !== 'win32') assert.strictEqual(fs.statSync(kf).mode & 0o777, 0o600);
  // chave antiga dentro do places.json (versões anteriores) migra para o arquivo e some do json
  const dir2 = fs.mkdtempSync(path.join(os.tmpdir(), 'eo-'));
  fs.writeFileSync(path.join(dir2, 'places.json'), JSON.stringify({ places: [], adminKey: 'chave-antiga-1234567890' }));
  const pl3 = fresh(dir2);
  assert.strictEqual(pl3.adminKey(), 'chave-antiga-1234567890');
  assert.ok(!fs.readFileSync(path.join(dir2, 'places.json'), 'utf8').includes('chave-antiga'));
  // ADMIN_KEY (variável de ambiente) tem prioridade
  const pl4 = createPlaces({ now, dataDir: fs.mkdtempSync(path.join(os.tmpdir(), 'eo-')), quiet: true, adminKey: 'definida-pelo-ambiente-123' });
  assert.ok(pl4.isAdmin('definida-pelo-ambiente-123'));
}

console.log('lugares: todos os testes passaram');
