'use strict';
// Camada HTTP de grupos, Esquematizador(a) e apresentações: parâmetros, permissões e o caminho completo.
const assert = require('assert');
const http = require('http');
const { server } = require('./relay.js');

const jpg = (s) => 'data:image/jpeg;base64,' + Buffer.from(s).toString('base64');
const U = { X2: ['f6666666', 'e'.repeat(32)], A: ['a1111111', 'a'.repeat(32)], B: ['b2222222', 'b'.repeat(32)], T: ['d4444444', 'd'.repeat(32)], X: ['e5555555', 'e'.repeat(32)] };
const LAT = -27.5954, LNG = -48.548;
const at = (n, e) => [LAT + n / 111320, LNG + e / (111320 * Math.cos(LAT * Math.PI / 180))];

server.listen(0, '127.0.0.1', async () => {
  const port = server.address().port;
  const call = (u, method, path, body, auth = true) => new Promise((ok, no) => {
    const [p, t] = U[u] || [u, 'z'.repeat(32)];
    const b = body === undefined ? null : JSON.stringify(body);
    const r = http.request({ host: '127.0.0.1', port, method, path: path + (auth ? (path.includes('?') ? '&' : '?') + `p=${p}&t=${t}` : ''), headers: b ? { 'content-type': 'application/json', 'content-length': Buffer.byteLength(b) } : {} }, (res) => {
      let d = ''; res.on('data', (c) => { d += c; }); res.on('end', () => { let j = null; try { j = JSON.parse(d); } catch (_) {} ok({ code: res.statusCode, j }); });
    });
    r.on('error', no); if (b) r.write(b); r.end();
  });
  const on = (u, n, e, sg, nick, th = nick) => { const [x, y] = at(n, e); return call(u, 'POST', '/v1/radar/on', { x, y, acc: 10, nick, thumb: jpg('foto-' + th), adult: true, r: 100, vis: true, pl: null, pub: true, sg }); };
  const near = (u, n, e, f) => { const [x, y] = at(n, e); return call(u, 'GET', `/v1/radar/near?x=${x}&y=${y}${f ? '&for=' + f : ''}`); };
  try {
    // sem token, nada
    assert.strictEqual((await call('a1111111', 'GET', '/v1/grupo/mine', undefined, false)).code, 400);
    assert.strictEqual((await call('A', 'GET', '/v1/grupo/mine')).j.length, 0);

    // entram no radar: A (Esquematizadora), B (amiga), T (estranho), X (fora de tudo)
    assert.strictEqual((await on('A', 0, 0, { w: 'e', a: 35, tp: [], sk: [] }, 'Ana')).code, 204);
    assert.strictEqual((await on('B', 10, 0, { w: 'm', a: 27, tp: ['cv'], sk: ['h'] }, 'Bia')).code, 204);
    assert.strictEqual((await on('T', 20, 10, { w: 'h', a: 30, tp: ['cv'], sk: ['m'] }, 'Tom')).code, 204);
    assert.strictEqual((await on('X', 30, 0, { w: 'h', a: 31, tp: ['cv'], sk: ['m'] }, 'Xis')).code, 204);
    assert.strictEqual((await on('A', 0, 0, { w: 'e', a: 17, tp: [], sk: [] }, 'Ana')).code, 400);      // 18+ também para quem esquematiza

    // Esquematizadora aparece para os outros, com a marca, sem dados e sem poder ser chamada
    const vb = (await near('T', 20, 10)).j.find((o) => o.id === U.A[0]);
    {   // a idade exata nunca sai: só a faixa
      const { ageBand } = require('./radar.js');
      assert.deepStrictEqual([17, 18, 24, 25, 29, 30, 34, 35, 44, 45, 54, 55, 99].map(ageBand), ['', '18–24', '18–24', '25–29', '25–29', '30–34', '30–34', '35–44', '35–44', '45–54', '45–54', '55+', '55+']);
      const vt = (await near('T', 20, 10)).j.find((o) => o.id === U.B[0]); assert.strictEqual(vt.a, '25–29');   // Bia tem 27
    }
    assert.ok(vb && vb.ex === 1 && vb.th && !vb.nick && !vb.w && !vb.a && !vb.tp);
    assert.strictEqual((await call('T', 'POST', `/v1/radar/like?to=${U.A[0]}&m=10`)).code, 400);
    assert.strictEqual((await call('T', 'GET', `/v1/radar/pics?to=${U.A[0]}`)).code, 403);

    // ---- grupo
    const at1 = Date.now() + 3600_000; const [gx, gy] = at(0, 0);
    const bad = await call('B', 'POST', `/v1/grupo/new?n=x&x=${gx}&y=${gy}&at=${at1}`); assert.strictEqual(bad.code, 400);
    const g = await call('B', 'POST', `/v1/grupo/new?n=${encodeURIComponent('Amigas da Vila')}&pn=Bar&x=${gx}&y=${gy}&r=60&at=${at1}&w=60&ap=approve&inv=owner&nick=Bia`);
    assert.strictEqual(g.code, 200); const { id, k } = g.j;
    assert.strictEqual((await call('A', 'GET', `/v1/grupo/peek?k=${k}`)).j.n, 'Amigas da Vila');
    assert.strictEqual((await call('A', 'GET', `/v1/grupo/peek?k=${'0'.repeat(24)}`)).code, 404);
    assert.strictEqual((await call('A', 'POST', `/v1/grupo/join?k=${k}&nick=Ana`)).j.st, 'pending');         // aprovação do criador
    assert.strictEqual((await call('A', 'POST', `/v1/grupo/decide?g=${id}&to=${U.A[0]}&ok=1`)).code, 403);    // só o criador decide
    assert.strictEqual((await call('B', 'POST', `/v1/grupo/decide?g=${id}&to=${U.A[0]}&ok=1`)).code, 204);
    const mine = (await call('A', 'GET', '/v1/grupo/mine')).j[0];
    assert.ok(mine.st === 'in' && mine.mem.length === 2 && !('k' in mine));                                    // convite só do criador
    assert.strictEqual((await call('X', 'GET', `/v1/grupo/pics?g=${id}`)).code, 403);                          // fora do grupo: nada
    assert.strictEqual((await call('X', 'POST', `/v1/grupo/photo?g=${id}`, { th: jpg('x') })).code, 403);
    assert.strictEqual((await call('A', 'POST', `/v1/grupo/photo?g=${id}`, { th: 'nao-e-foto' })).code, 400);
    assert.strictEqual((await call('A', 'POST', `/v1/grupo/photo?g=${id}`, { th: jpg('provisoria') })).code, 204);
    assert.strictEqual((await call('A', 'POST', `/v1/grupo/set?g=${id}&inv=members`)).code, 403);              // só o criador muda regra
    assert.strictEqual((await call('B', 'POST', `/v1/grupo/set?g=${id}&inv=members&ap=open`)).code, 204);
    assert.ok((await call('A', 'GET', '/v1/grupo/mine')).j[0].k);                                               // agora ela recebe o link
    const rot = await call('B', 'POST', `/v1/grupo/rotate?g=${id}`); assert.ok(/^[0-9a-f]{24}$/.test(rot.j.k) && rot.j.k !== k);
    assert.strictEqual((await call('X', 'POST', `/v1/grupo/join?k=${k}&nick=Xis`)).code, 404);                // o link antigo morreu
    assert.strictEqual((await call('X', 'POST', `/v1/grupo/join?k=${rot.j.k}&nick=Xis`)).j.st, 'in');         // entrada livre
    assert.strictEqual((await call('B', 'POST', `/v1/grupo/kick?g=${id}&to=${U.X[0]}`)).code, 204);
    assert.strictEqual((await call('X', 'POST', `/v1/grupo/join?k=${rot.j.k}&nick=Xis`)).code, 403);          // removido não volta
    assert.strictEqual((await call('T', 'POST', `/v1/grupo/join?k=zz&nick=Tom`)).code, 404);
    assert.strictEqual((await call('B', 'POST', '/v1/grupo/kick?g=zz&to=' + U.A[0])).code, 400);

    // ---- apresentar: A (Esquematizadora) → amiga B → estranho T
    assert.deepStrictEqual((await call('A', 'GET', '/v1/apres/mates')).j, [{ id: U.B[0], nick: 'Bia', on: 1 }]);
    assert.deepStrictEqual((await near('A', 0, 0)).j, []);                                                     // sem escolher amigo, não vê nada
    const seen = (await near('A', 0, 0, U.B[0])).j; assert.deepStrictEqual(seen.map((o) => o.id).sort(), [U.T[0], U.X[0]].sort());
    assert.ok(seen.every((o) => o.th && !o.nick && !o.w && !o.a));                                         // só a foto pequena
    const ph = 'Minha amiga quer ficar com você';
    assert.strictEqual((await call('A', 'POST', `/v1/apres/new?for=${U.B[0]}&to=${U.T[0]}&x=oi`)).code, 400);   // frase curta
    assert.strictEqual((await call('A', 'POST', `/v1/apres/new?for=${U.X[0]}&to=${U.T[0]}&x=${encodeURIComponent(ph)}`)).code, 403);   // não é amigo
    const ap = await call('A', 'POST', `/v1/apres/new?for=${U.B[0]}&to=${U.T[0]}&x=${encodeURIComponent(ph)}`); assert.strictEqual(ap.code, 200);
    assert.deepStrictEqual((await call('T', 'GET', '/v1/radar/mine')).j.inc, []);                              // nada chega a T antes de B autorizar
    const inb = (await call('B', 'GET', '/v1/apres/mine')).j.inc[0];
    assert.ok(inb.t === ph && inb.nick === 'Ana' && inb.th.length === 1);
    assert.strictEqual((await call('A', 'POST', `/v1/apres/decide?r=${inb.r}&ok=1`)).code, 403);
    assert.strictEqual((await call('B', 'POST', `/v1/apres/decide?r=${inb.r}&ok=1`)).code, 200);
    assert.deepStrictEqual((await call('T', 'GET', '/v1/radar/mine')).j.inc.map((i) => i.v.t), [ph]);
    // A é Esquematizadora: T não pode trocar (ela não tem perfil de paquera); o interesse da amiga continua
    assert.strictEqual((await call('T', 'POST', `/v1/apres/swap?from=${U.B[0]}`)).code, 409);
    assert.strictEqual((await call('T', 'POST', '/v1/apres/swap?from=zz')).code, 400);
    assert.strictEqual((await call('T', 'POST', `/v1/radar/like?to=${U.B[0]}&m=10`)).j.match, true);         // "também quero": esquema com a amiga
    const e = (await call('B', 'GET', '/v1/radar/mine')).j; assert.ok(e.matches.includes(U.T[0]) && e.ask.includes(U.T[0]) && e.ap.length === 0);
    assert.strictEqual((await call('B', 'POST', `/v1/radar/act?to=${U.T[0]}&a=ok`)).code, 204);   // ela aceita a aproximação
    // em esquema: para o Tom, todo o resto vira ponto (sem foto); só a Bia segue como pessoa
    const tn = (await near('T', 20, 10)).j; const tb = tn.find((o) => o.id === U.B[0]);
    assert.ok(tb && tb.ph === 1 && tb.th && tn.filter((o) => o.id !== U.B[0]).every((o) => o.ph === 0 && !o.th && !o.nick));
    assert.ok(tn.some((o) => o.id === U.X[0] && o.ph === 0));
    assert.strictEqual((await call('B', 'POST', `/v1/grupo/end?g=${id}`)).code, 204);
    assert.strictEqual((await call('A', 'GET', '/v1/grupo/mine')).j.length, 0);
    // ---- amigos(as) fora de grupo, por link
    assert.deepStrictEqual((await call('T', 'GET', '/v1/amigo/mine')).j, []);
    assert.strictEqual((await call('T', 'POST', '/v1/amigo/new?nick=x')).code, 400);
    const fk = (await call('T', 'POST', '/v1/amigo/new?nick=Tom')).j.k; assert.ok(/^[0-9a-f]{24}$/.test(fk));
    assert.strictEqual((await call('X', 'GET', `/v1/amigo/peek?k=${fk}`)).j.nick, 'Tom');
    assert.strictEqual((await call('T', 'POST', `/v1/amigo/join?k=${fk}&nick=Tom`)).code, 400);      // não dá para se adicionar
    assert.strictEqual((await call('X', 'POST', `/v1/amigo/join?k=${fk}&nick=Xis`)).code, 200);
    assert.strictEqual((await call('X', 'POST', `/v1/amigo/join?k=${fk}&nick=Xis`)).code, 404);      // convite de uso único
    assert.deepStrictEqual((await call('T', 'GET', '/v1/amigo/mine')).j.map((f) => [f.nick, f.on]), [['Xis', 1]]);
    assert.ok((await call('T', 'GET', '/v1/apres/mates')).j.some((m) => m.id === U.X[0] && m.nick === 'Xis' && m.on === 1));   // já pode fazer esquema para ele(a)
    const fid = (await call('X', 'GET', '/v1/amigo/mine')).j.length; assert.strictEqual(fid, 1);

    // ---- bloqueados: valem para os dois lados, além da noite
    assert.strictEqual((await call('T', 'POST', `/v1/radar/block?to=${U.X[0]}`)).code, 204);
    assert.deepStrictEqual((await call('T', 'GET', '/v1/amigo/mine')).j, []);                          // bloquear desfaz a amizade
    const gt = (await near('T', 20, 10)).j.find((o) => o.id === U.X[0]);
    assert.ok(gt && gt.bk === 1 && gt.th && !gt.nick && !gt.w && !gt.a && !gt.tp);                      // cinza, só a foto
    assert.ok(!(await near('X', 30, 0)).j.some((o) => o.id === U.T[0]));                                 // quem foi bloqueado não vê o outro
    assert.strictEqual((await call('T', 'POST', `/v1/radar/like?to=${U.X[0]}&m=10`)).code, 400);
    assert.strictEqual((await call('X', 'POST', `/v1/radar/like?to=${U.T[0]}&m=10`)).code, 400);
    assert.strictEqual((await call('T', 'POST', `/v1/radar/pics?to=${U.X[0]}`)).code === 200, false);
    // no dia seguinte o apelido muda, o aparelho é o mesmo: continua bloqueado
    assert.strictEqual((await on('X2', 30, 0, { w: 'h', a: 31, tp: ['cv'], sk: ['m'] }, 'Xis')).code, 204);
    const g2 = (await near('T', 20, 10)).j.find((o) => o.id === U.X2[0]); assert.ok(g2 && g2.bk === 1);
    assert.ok(!(await near('X2', 30, 0)).j.some((o) => o.id === U.T[0]));
    const lst = (await call('T', 'GET', '/v1/bloq/mine')).j; assert.strictEqual(lst.length, 1); assert.ok(/^[0-9a-f]{12}$/.test(lst[0].b) && lst[0].th);
    assert.strictEqual((await call('X', 'POST', `/v1/bloq/off?b=${lst[0].b}`)).code, 404);              // quem foi bloqueado não desbloqueia
    assert.strictEqual((await call('T', 'POST', `/v1/bloq/off?b=${lst[0].b}`)).code, 204);
    assert.deepStrictEqual((await call('T', 'GET', '/v1/bloq/mine')).j, []);
    const free = (await near('T', 20, 10)).j.find((o) => o.id === U.X2[0]); assert.ok(free && !free.bk && free.ph === 0);   // sem cinza (e, em esquema com a Bia, é só um ponto)   // voltou ao normal
    // ---- avisos com a tela apagada e segundo plano
    const pk = await call('A', 'GET', '/v1/push/key', undefined, false); assert.strictEqual(Buffer.from(pk.j.k, 'base64url').length, 65);
    assert.strictEqual((await call('A', 'POST', '/v1/push/sub', { endpoint: 'http://x', keys: {} })).code, 400);
    const ecdh = require('crypto').createECDH('prime256v1'); const kb = ecdh.generateKeys();
    assert.strictEqual((await call('A', 'POST', '/v1/push/sub', { endpoint: 'https://push.example.test/x', keys: { p256dh: kb.toString('base64url'), auth: require('crypto').randomBytes(16).toString('base64url') } })).code, 204);
    assert.ok(require('./relay.js').wpush.has(require('crypto').createHash('sha256').update(U.A[1]).digest('hex')));
    assert.strictEqual((await call('A', 'POST', '/v1/push/off')).code, 204);
    assert.strictEqual((await call('T', 'POST', '/v1/radar/bg')).code, 204);                              // a tela apagou: segue ativa
    assert.strictEqual((await call('zzzzzzzz', 'POST', '/v1/radar/bg')).code, 400);
    assert.strictEqual((await on('T', 20, 10, { w: 'h', a: 30, tp: ['cv'], sk: ['m'] }, 'Tom')).code, 204);   // voltou ao app: renovou
    // ---- convite para sair (T e X são amigos): T chama X; X aceita; link para quem não é do app
    {
      const fk2 = (await call('T', 'POST', '/v1/amigo/new?nick=Tom')).j.k; assert.strictEqual((await call('X2', 'POST', `/v1/amigo/join?k=${fk2}&nick=Xis`)).code, 200);
      const xid = (await call('T', 'GET', '/v1/amigo/mine')).j.find((f) => f.nick === 'Xis');
      assert.strictEqual(xid.id, U.X2[0]);                                                                 // amigo no app: vem o id para chamar
      const [sx, sy] = at(0, 0); const when = Date.now() + 2 * 3600_000;
      const mk = await call('T', 'POST', `/v1/saida/new?pn=Bar&x=${sx}&y=${sy}&at=${when}&nick=Tom&to=${U.X2[0]},${U.B[0]}`);
      assert.strictEqual(mk.code, 200); assert.strictEqual(mk.j.n, 1);                                    // B não é amigo de T: não é chamado
      const inc = (await call('X2', 'GET', '/v1/saida/mine')).j.inc; assert.strictEqual(inc.length, 1); assert.strictEqual(inc[0].nick, 'Tom');
      assert.strictEqual((await call('B', 'GET', '/v1/saida/mine')).j.inc.length, 0);
      assert.strictEqual((await call('B', 'POST', `/v1/saida/resp?s=${mk.j.id}&ok=1`)).code, 404);       // por id só quem foi chamado
      assert.strictEqual((await call('X2', 'POST', `/v1/saida/resp?s=${mk.j.id}&ok=1`)).code, 204);
      assert.deepStrictEqual((await call('T', 'GET', '/v1/saida/mine')).j.out[0].yes, ['Xis']);
      assert.strictEqual((await call('B', 'GET', `/v1/saida/peek?k=${mk.j.k}`)).j.nick, 'Tom');
      assert.strictEqual((await call('B', 'POST', `/v1/saida/resp?k=${mk.j.k}&ok=1&nick=Bia`)).code, 204);   // pelo link do WhatsApp
      assert.deepStrictEqual((await call('T', 'GET', '/v1/saida/mine')).j.out[0].yes, ['Xis', 'Bia']);
      assert.strictEqual((await call('T', 'POST', `/v1/saida/new?pn=Bar&x=999&y=0&at=${when}`)).code, 400);
      assert.strictEqual((await call('X2', 'POST', `/v1/saida/cancel?s=${mk.j.id}`)).code, 404);
      assert.strictEqual((await call('T', 'POST', `/v1/saida/cancel?s=${mk.j.id}`)).code, 204);
      // foto padrão (só amigos(as)), convite pelo id da lista (vale também com o amigo fora do app) e parceiro(a)
      assert.strictEqual((await call('X2', 'POST', '/v1/amigo/photo', { th: 'nao-e-jpeg' })).code, 400);
      assert.strictEqual((await call('X2', 'POST', '/v1/amigo/photo', { th: jpg('foto-padrao-xis') })).code, 204);
      assert.strictEqual((await call('T', 'GET', '/v1/amigo/pics')).j[xid.f], jpg('foto-padrao-xis'));
      assert.deepStrictEqual((await call('B', 'GET', '/v1/amigo/pics')).j, {});                              // quem não é amigo não vê
      const mk2 = await call('T', 'POST', `/v1/saida/new?pn=Bar&x=${sx}&y=${sy}&at=${when}&nick=Tom&to=${xid.f}`);
      assert.strictEqual(mk2.j.n, 1);
      const inc2 = (await call('X2', 'GET', '/v1/saida/mine')).j.inc; assert.strictEqual(inc2.length, 1); assert.ok(!('ow' in inc2[0]));
      await call('T', 'POST', '/v1/amigo/photo', { th: jpg('foto-padrao-tom') });
      assert.strictEqual((await call('X2', 'GET', '/v1/saida/mine')).j.inc[0].th, jpg('foto-padrao-tom'));  // o convite mostra a foto de quem chamou (amigo)
      assert.strictEqual((await call('T', 'POST', `/v1/saida/cancel?s=${mk2.j.id}`)).code, 204);
      assert.strictEqual((await call('T', 'POST', '/v1/amigo/par?f=' + xid.f)).code, 204);
      let fl = (await call('T', 'GET', '/v1/amigo/mine')).j.find((f) => f.f === xid.f); assert.strictEqual(fl.par, 1); assert.strictEqual(fl.parOk, 0);
      const tf = (await call('X2', 'GET', '/v1/amigo/mine')).j[0]; assert.strictEqual((await call('X2', 'POST', '/v1/amigo/par?f=' + tf.f)).code, 204);
      fl = (await call('T', 'GET', '/v1/amigo/mine')).j.find((f) => f.f === xid.f); assert.strictEqual(fl.parOk, 1);   // os dois marcaram
      assert.strictEqual((await call('T', 'POST', '/v1/amigo/par?f=' + '0'.repeat(12))).code, 404);
      assert.strictEqual((await call('T', 'POST', '/v1/amigo/par')).code, 204);                              // desmarca
      assert.strictEqual((await call('T', 'GET', '/v1/amigo/mine')).j.find((f) => f.f === xid.f).par, 0);
      // grupo: B cria já com T e X escolhidos; só amigo(a) vira convidado(a)
      const gg = await call('X2', 'POST', `/v1/grupo/new?n=${encodeURIComponent('Rolê do X')}&x=${sx}&y=${sy}&at=${when}&nick=Xis&add=${U.T[0]},${U.B[0]}`);
      assert.strictEqual(gg.code, 200);
      const ti = (await call('T', 'GET', '/v1/grupo/mine')).j.find((o) => o.id === gg.j.id); assert.strictEqual(ti.st, 'invited'); assert.strictEqual(ti.from, 'Xis');
      assert.strictEqual((await call('B', 'GET', '/v1/grupo/mine')).j.filter((o) => o.id === gg.j.id).length, 0);
      assert.strictEqual((await call('T', 'POST', `/v1/grupo/answer?g=${gg.j.id}&ok=1`)).code, 204);
      assert.strictEqual((await call('T', 'GET', '/v1/grupo/mine')).j.find((o) => o.id === gg.j.id).st, 'in');
      const gm = (await call('X2', 'GET', '/v1/grupo/mine')).j.find((o) => o.id === gg.j.id).mem; assert.ok(gm.every((m) => m.ph > 0));   // foto padrão como último recurso
      const gp = (await call('X2', 'GET', `/v1/grupo/pics?g=${gg.j.id}`)).j; assert.ok(gp[U.T[0]]);   // a foto do dia (radar) vale mais que a padrão
    }
    console.log('grupos e apresentações (HTTP): todos os testes passaram');
  } catch (err) { console.error(err); process.exitCode = 1; }
  server.close(); setTimeout(() => process.exit(process.exitCode || 0), 100);
});
