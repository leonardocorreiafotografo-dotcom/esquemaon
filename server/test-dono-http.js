'use strict';
const assert = require('assert');
const http = require('http');
const { server, places, acct } = require('./relay.js');
const jr = (port, method, path, body, token, hdr) => new Promise((ok, no) => {
  const b = body === undefined ? null : JSON.stringify(body);
  const r = http.request({ host: '127.0.0.1', port, method, path, headers: { ...(b ? { 'content-type': 'application/json', 'content-length': Buffer.byteLength(b) } : {}), ...(token ? { authorization: 'Bearer ' + token } : {}), ...(hdr || {}) } }, (res) => { const c = []; res.on('data', (d) => c.push(d)); res.on('end', () => { const t = Buffer.concat(c); let j = null; try { j = JSON.parse(t.toString()); } catch (_) { } ok({ code: res.statusCode, j, t, h: res.headers }); }); });
  r.on('error', no); if (b) r.write(b); r.end();
});
server.listen(0, '127.0.0.1', async () => {
  const port = server.address().port; const ADMIN = { 'x-admin-key': places.adminKey() };
  try {
    const page = await jr(port, 'GET', '/v1/dono'); assert.strictEqual(page.code, 200); assert.ok(/content-security-policy/i.test(JSON.stringify(page.h)));
    // lugar criado por qualquer um: nome filtrado (3 palavras, sem palavrão)
    const tk = 'a'.repeat(24);
    const spot = (n, t = tk, p = 'aaaaaaaa') => jr(port, 'POST', `/v1/spot?p=${p}&t=${t}&lat=-10.9&lng=-37.07&x=-10.9&y=-37.07&n=${encodeURIComponent(n)}`);
    assert.strictEqual((await spot('Bar do Zé Pizzaria')).code, 400);
    assert.strictEqual((await spot('Bar do Cuzão')).code, 400);
    const s1 = await spot('Bar do Zé'); assert.strictEqual(s1.code, 200); const id = s1.j.id;
    // cadastro
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/registrar', { email: 'x', user: 'dono1', pass: '12345678' })).code, 400);
    const rg = await jr(port, 'POST', '/v1/dono/registrar', { email: 'dono1@bar.com', user: 'dono1', pass: 'segredo123' }); assert.strictEqual(rg.code, 200); const T = rg.j.token;
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/entrar', { login: 'dono1', pass: 'errada123' })).code, 401);
    assert.strictEqual((await jr(port, 'GET', '/v1/dono/eu')).code, 401);
    assert.strictEqual((await jr(port, 'GET', '/v1/dono/eu', undefined, T)).j.places.length, 0);
    // buscar e reivindicar
    const bu = await jr(port, 'GET', '/v1/dono/buscar?q=' + encodeURIComponent('zé'), undefined, T); assert.ok(bu.j.some((o) => o.id === id && o.livre));
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/reivindicar', { id, contato: '(79) 99999-0000' }, T)).code, 204);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/editar', { id, n: 'Bar do Zé Oficial' }, T)).code, 403);     // ainda não conferido
    assert.strictEqual((await jr(port, 'GET', '/v1/admin/contas')).code, 403);
    const ct = await jr(port, 'GET', '/v1/admin/contas', undefined, null, ADMIN); assert.strictEqual(ct.j.claims.filter((c) => c.st === 'novo').length, 1);
    assert.strictEqual((await jr(port, 'POST', '/v1/admin/conta/aprovar?cid=' + ct.j.claims[0].cid, undefined, null, ADMIN)).code, 200);
    // editar só depois do pagamento; plano, pagamento, marca
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/editar', { id, n: 'Bar do Zé Oficial' }, T)).code, 402);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/marca', { id, col: '#ff2d55' }, T)).code, 402);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/plano', { id, plan: 'marca' }, T)).code, 204);
    assert.strictEqual((await jr(port, 'POST', `/v1/admin/pago?id=${id}&plan=marca&dias=30`, undefined, null, ADMIN)).code, 204);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/editar', { id, n: 'Bar do Zé Oficial' }, T)).code, 204);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/editar', { id, n: 'Puta Bar' }, T)).code, 400);
    const PNG = 'data:image/png;base64,' + Buffer.concat([Buffer.from('89504e47', 'hex'), Buffer.alloc(200, 7)]).toString('base64');
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/marca', { id, col: '#ff2d55', logo: PNG }, T)).code, 204);
    assert.strictEqual((await jr(port, 'GET', '/v1/logo?id=' + id)).code, 404);                    // logo só depois de aprovada
    assert.strictEqual((await jr(port, 'POST', `/v1/admin/logo?id=${id}&ok=1`, undefined, null, ADMIN)).code, 204);
    const lg = await jr(port, 'GET', '/v1/logo?id=' + id); assert.strictEqual(lg.code, 200); assert.strictEqual(lg.h['content-type'], 'image/png');
    const pl = await jr(port, 'GET', '/v1/places?lat=-10.9&lng=-37.07&r=1'); const o = pl.j.find((x) => x.id === id);
    assert.strictEqual(o.n, 'Bar do Zé Oficial'); assert.strictEqual(o.col, '#ff2d55'); assert.strictEqual(o.lg, 1); assert.strictEqual(o.cred, true);
    const mv = await jr(port, 'GET', '/v1/dono/movimento?id=' + id, undefined, T); assert.strictEqual(mv.code, 200);
    // equipe: o gerente entra e edita, mas não escolhe plano
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/equipe', { user: 'gerente1', pass: 'gerente123' }, T)).code, 200);
    const gl = await jr(port, 'POST', '/v1/dono/entrar', { login: 'gerente1', pass: 'gerente123' }); assert.strictEqual(gl.code, 200);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/editar', { id, n: 'Zé Bar Oficial' }, gl.j.token)).code, 204);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/plano', { id, plan: 'completo' }, gl.j.token)).code, 403);
    // quem passa por aqui não renomeia o lugar
    const rn = await jr(port, 'POST', `/v1/here?p=aaaaaaaa&t=${tk}&id=${id}&s=reg&lat=-10.9&lng=-37.07&n=Trocado`); assert.ok([204, 400].includes(rn.code));
    assert.strictEqual(places.get(id).n, 'Zé Bar Oficial');
    // festa destaque: cadastrada com plano, detalhes e link; aparece 10 dias antes, brilha e tem a logo sólida
    { const from = Date.now() + 10 * 86400_000;
      const fe = await jr(port, 'POST', '/v1/dono/local', { n: 'Baile Neon', lat: -10.91, lng: -37.07, contato: '(79) 99999-0000', from, until: from + 6 * 3600_000, plano: 'festa_destaque', info: 'DJ convidado', link: 'ingressos.exemplo.com/neon' }, T);
      assert.strictEqual(fe.code, 200); const fid = fe.j.id;
      const c2 = (await jr(port, 'GET', '/v1/admin/contas', undefined, null, ADMIN)).j.claims.find((c) => c.id === fid && c.st === 'novo');
      await jr(port, 'POST', '/v1/admin/conta/aprovar?cid=' + c2.cid, undefined, null, ADMIN);
      assert.strictEqual((await jr(port, 'POST', `/v1/admin/pago?id=${fid}&plan=festa_destaque`, undefined, null, ADMIN)).code, 204);
      let fo = (await jr(port, 'GET', '/v1/places?lat=-10.91&lng=-37.07&r=1')).j.find((x) => x.id === fid);
      assert.ok(fo && fo.hl === 1 && fo.ls === 1); assert.deepStrictEqual([fo.ev.info, fo.ev.link], ['DJ convidado', 'https://ingressos.exemplo.com/neon']);
      assert.strictEqual((await jr(port, 'POST', '/v1/dono/festa', { id: fid, info: 'DJ e banda', link: 'javascript:alert(1)' }, T)).code, 400);
      assert.strictEqual((await jr(port, 'POST', '/v1/dono/festa', { id: fid, info: 'DJ e banda', link: 'https://sympla.com.br/neon' }, T)).code, 204);
      fo = (await jr(port, 'GET', '/v1/places?lat=-10.91&lng=-37.07&r=1')).j.find((x) => x.id === fid); assert.deepStrictEqual([fo.ev.info, fo.ev.link], ['DJ e banda', 'https://sympla.com.br/neon']);
      assert.strictEqual((await jr(port, 'GET', '/v1/dono/endereco?cidade=Itapema&uf=X1', undefined, T)).code, 400); assert.strictEqual((await jr(port, 'GET', '/v1/dono/endereco?cidade=&uf=SC', undefined, T)).code, 400);   // cidade + estado válidos são obrigatórios
      const br = (await jr(port, 'GET', '/v1/places?lat=-23.55&lng=-46.63&f=1')).j; assert.ok(br.some((x) => x.id === fid && x.ev) && br.every((x) => x.ev));   // festa aparece no Brasil todo, longe de qualquer raio
      const bas = await jr(port, 'POST', '/v1/dono/local', { n: 'Baile Simples', lat: -10.92, lng: -37.07, contato: '(79) 99999-0000', from, until: from + 2 * 86400_000, plano: 'festa' }, T);
      assert.strictEqual(bas.code, 400); }
    // cupom de 100% de desconto: só o dono do app cria; o dono do lugar resgata uma vez
    assert.strictEqual((await jr(port, 'POST', '/v1/admin/cupom?dias=30')).code, 403);
    const cu = await jr(port, 'POST', '/v1/admin/cupom?plan=marca&dias=30&nota=teste', undefined, null, ADMIN); assert.strictEqual(cu.code, 200); assert.ok(/^EO-/.test(cu.j.cupom));
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/cupom', { id, codigo: 'EO-ZZZZZZZZ' }, T)).code, 404);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/cupom', { id, codigo: cu.j.cupom }, gl.j.token)).code, 403);    // gerente não resgata
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/cupom', { id, codigo: cu.j.cupom }, T)).code, 204);
    assert.strictEqual((await jr(port, 'POST', '/v1/dono/cupom', { id, codigo: cu.j.cupom }, T)).code, 409);
    assert.strictEqual((await jr(port, 'GET', '/v1/admin/contas', undefined, null, ADMIN)).j.cupons[0].used.user.length > 0, true);
    assert.strictEqual((await jr(port, 'POST', '/v1/admin/cupom/cancelar?code=' + cu.j.cupom, undefined, null, ADMIN)).code, 404);   // já usado
    // sair
    await jr(port, 'POST', '/v1/dono/sair', {}, T); assert.strictEqual((await jr(port, 'GET', '/v1/dono/eu', undefined, T)).code, 401);
    console.log('painel do dono (HTTP): todos os testes passaram');
  } catch (e) { console.error(e); process.exitCode = 1; }
  server.close(); process.exit(process.exitCode || 0);
});
