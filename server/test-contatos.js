'use strict';
// Contatos (amigos e bloqueados): regras e persistência entre reinícios.
const assert = require('assert'); const fs = require('fs'); const os = require('os'); const path = require('path');
const { createContatos } = require('./contatos.js');
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'eo-ct-'));
const dev = { a1: 'DA', b1: 'DB', c1: 'DC', b2: 'DB' };          // apelidos da noite -> aparelho (b1 e b2: o mesmo aparelho em noites diferentes)
const mk = () => createContatos({ dataDir: dir, dkOf: (p) => dev[p] || null, pOf: (d) => Object.keys(dev).reverse().find((p) => dev[p] === d) || null });
let c = mk();

// amigos
assert.strictEqual(c.invite('zz', 'Ana').code, 400);                       // aparelho desconhecido
assert.strictEqual(c.invite('a1', 'x').code, 400);
const k = c.invite('a1', 'Ana').k;
assert.deepStrictEqual(c.peek(k), { nick: 'Ana' }); assert.strictEqual(c.peek('0'.repeat(24)), null);
assert.strictEqual(c.join('a1', k, 'Ana').code, 400);                       // não se adiciona
assert.strictEqual(c.join('b1', k, 'Bia').code, 200);
assert.strictEqual(c.join('c1', k, 'Cia').code, 404);                       // uso único
assert.ok(c.areFriends('a1', 'b1') && c.areFriends('b2', 'a1'));            // o aparelho é o mesmo em outra noite
assert.deepStrictEqual(c.friends('a1').map((f) => f.nick), ['Bia']);
let k2; for (let i = 0; i < 5; i++) { const r = c.invite('a1', 'Ana'); assert.strictEqual(r.code, 200); k2 = r.k; }
assert.strictEqual(c.invite('a1', 'Ana').code, 429);                         // até 5 convites vivos (o primeiro foi usado)

// bloqueio: dois lados, além da noite, desfaz amizade, só quem bloqueou desbloqueia
assert.strictEqual(c.block('a1', 'b1', 'data:image/jpeg;base64,AAAA'), 204);
assert.ok(!c.areFriends('a1', 'b1'));
assert.ok(c.blocked('a1', 'b1') && c.blocked('b1', 'a1') && c.blocked('b2', 'a1') && !c.blocked('a1', 'c1'));
assert.ok(c.blockedBy('a1', 'b2') && !c.blockedBy('b1', 'a1'));
assert.strictEqual(c.block('a1', 'a1'), 400);
assert.strictEqual(c.join('b1', k2, 'Bia').code, 403);  // bloqueado não vira amigo de novo
const l = c.blockList('a1'); assert.strictEqual(l.length, 1); assert.strictEqual(l[0].th, 'data:image/jpeg;base64,AAAA');
assert.strictEqual(c.blockList('b1').length, 0);

// reinício do servidor: continua valendo
c = mk(); assert.ok(c.blocked('a1', 'b2')); assert.strictEqual(c.blockList('a1').length, 1);
assert.strictEqual(c.unblock('b1', { b: l[0].b }), null);                    // quem foi bloqueado não desbloqueia
assert.deepStrictEqual(c.unblock('a1', { b: l[0].b }), ['b1']);
assert.ok(!c.blocked('a1', 'b1')); c = mk(); assert.ok(!c.blocked('a1', 'b1'));
assert.ok(fs.readFileSync(path.join(dir, 'contatos.json'), 'utf8').indexOf('b1') === -1);   // nada de apelido do dia a mais (só os que ficaram na lista)
fs.rmSync(dir, { recursive: true });
console.log('contatos: todos os testes passaram');
