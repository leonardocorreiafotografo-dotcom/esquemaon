'use strict';
/*
 * Painéis web servidos pelo próprio repasse (caminhos dentro de /v1/, que o nginx já encaminha):
 *   Chaves vão SEMPRE no cabeçalho (x-admin-key / x-manager-key), nunca na URL (que fica em registros e no histórico).
 *   /v1/admin    dono do app: pedidos de credenciamento; aprovar gera o código do gerente (cobrança é feita por fora)
 *   /v1/gerente  gerente credenciado: pessoas agora, indo, e média por hora de cada dia da semana
 */
const STYLE = `
:root{--bg:#0D0E12;--card:#181A20;--line:#262932;--on:#00E676;--friend:#7C4DFF;--text:#F4F4F6;--text2:#A3AAB6;--danger:#FF5252;color-scheme:dark}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:16px/1.5 system-ui,-apple-system,"Segoe UI",sans-serif}
main{width:min(960px,100% - 32px);margin:32px auto}h1{font-size:1.6rem;margin:0 0 4px}h2{font-size:1.15rem;margin:28px 0 10px}
p.s{color:var(--text2);margin:0 0 20px}.card{background:var(--card);border:1px solid var(--line);border-radius:16px;padding:16px 18px;margin:10px 0}
label{display:block;font-size:.9rem;color:var(--text2);margin:10px 0 4px}input{width:100%;padding:11px 12px;border-radius:10px;border:1px solid var(--line);background:#0f1115;color:var(--text);font:inherit}
button{padding:11px 18px;border-radius:999px;border:0;background:var(--on);color:#05140C;font:700 .95rem system-ui,sans-serif;cursor:pointer;margin:12px 8px 0 0}
button.g{background:transparent;color:var(--text);border:1px solid var(--line)}button:focus-visible,input:focus-visible{outline:3px solid var(--on);outline-offset:2px}
.row{display:flex;flex-wrap:wrap;gap:12px}.kpi{flex:1 1 160px}.kpi b{display:block;font-size:2rem;color:var(--on);font-variant-numeric:tabular-nums}
.err{color:var(--danger)}.code{font:700 1.3rem ui-monospace,monospace;color:var(--on);word-break:break-all}.mut{color:var(--text2);font-size:.9rem}
.tag{display:inline-block;font-size:.78rem;padding:2px 10px;border-radius:999px;border:1px solid var(--line);color:var(--text2)}
.days{display:flex;flex-wrap:wrap;gap:6px;margin:6px 0 10px}.days button{margin:0;padding:7px 13px;background:transparent;color:var(--text2);border:1px solid var(--line)}
.days button[aria-pressed=true]{background:var(--on);color:#05140C;border-color:var(--on)}svg{width:100%;height:auto;display:block}
`;

const page = (title, body, script) => `<!DOCTYPE html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>${title}</title><style>${STYLE}</style></head><body><main>${body}</main><script>${script}</script></body></html>`;

const ADMIN = page('EsquemaOn · administração', `
<h1>Administração do EsquemaOn</h1><p class="s">Pedidos de credenciamento dos lugares. Cobre pelo canal combinado com o lugar e só depois aprove: a aprovação gera o código do gerente.</p>
<div class="card" id="login"><label for="k">Chave de administrador</label><input id="k" type="password" autocomplete="off">
<p class="mut">A chave fica no servidor: <code>sudo cat /var/lib/esquemaon/admin.key</code> (ou a variável ADMIN_KEY).</p><button id="entrar">Entrar</button><p class="err" id="e"></p></div>
<section id="lista" hidden><h2>Pedidos</h2><div id="claims"></div><h2>Denúncias</h2><div id="reports"></div></section>`, `
const $=(i)=>document.getElementById(i);let K=sessionStorage.getItem('eo_k')||'';
async function load(){const r=await fetch('/v1/admin/claims',{headers:{'x-admin-key':K}});if(!r.ok){$('e').textContent='Chave inválida.';$('lista').hidden=true;$('login').hidden=false;return}
sessionStorage.setItem('eo_k',K);$('login').hidden=true;$('lista').hidden=false;fetch('/v1/admin/reports',{headers:{'x-admin-key':K}}).then(r=>r.json()).then(L=>{const R=$('reports');R.innerHTML='';if(!L.length)R.innerHTML='<p class="mut">Nenhuma denúncia.</p>';const W={assedio:'Desrespeito ou assédio',insistente:'Insistência depois do não',falso:'Perfil falso ou menor de idade'};for(const x of L){const d=document.createElement('div');d.className='card';const b=document.createElement('b');b.textContent=(W[x.why]||x.why)+' · contra '+x.who;const m=document.createElement('div');m.className='mut';m.textContent='Por '+x.by+' · aparelho '+(x.dv||'-')+' · lugar '+(x.id||'-')+' · '+new Date(x.at).toLocaleString('pt-BR');d.append(b,m);R.append(d)}});const l=await r.json();const c=$('claims');c.innerHTML='';
if(!l.length)c.innerHTML='<p class="mut">Nenhum pedido ainda.</p>';
for(const x of l){const d=document.createElement('div');d.className='card';
d.innerHTML='<b></b> <span class="tag"></span><div class="mut"></div><div class="mut"></div><div class="out"></div>';
d.querySelector('b').textContent=x.n||'(sem nome)';d.querySelector('.tag').textContent=x.st;
d.querySelectorAll('.mut')[0].textContent='Quem pediu: '+(x.who||'-')+' · Contato: '+x.contact;
d.querySelectorAll('.mut')[1].textContent='Lugar '+x.id+' · '+new Date(x.at).toLocaleString('pt-BR');
if(x.st==='novo'){const a=document.createElement('button');a.textContent='Aprovar (já pago)';a.onclick=()=>act('approve',x.cid,d);
const b=document.createElement('button');b.className='g';b.textContent='Recusar';b.onclick=()=>act('reject',x.cid,d);d.append(a,b)}c.append(d)}}
async function act(w,cid,d){const r=await fetch('/v1/admin/'+w+'?cid='+cid,{method:'POST',headers:{'x-admin-key':K}});
if(w==='approve'&&r.ok){const j=await r.json();const o=d.querySelector('.out');o.innerHTML='<p>Envie ao gerente. Ele entra em <b>/v1/gerente</b> com:</p><p>Lugar: <span class="code"></span></p><p>Código: <span class="code"></span></p><p class="mut">O código só aparece agora. Guarde-o.</p>';
o.querySelectorAll('.code')[0].textContent=j.id;o.querySelectorAll('.code')[1].textContent=j.code;d.querySelectorAll('button').forEach(b=>b.remove())}else load()}
$('entrar').onclick=()=>{K=$('k').value.trim();load()};$('k').onkeydown=(e)=>{if(e.key==='Enter')$('entrar').click()};if(K)load();`);

const GERENTE = page('EsquemaOn · painel do lugar', `
<h1>Painel do lugar</h1><p class="s">Movimento do seu lugar no EsquemaOn. Só números: ninguém é identificado.</p>
<div class="card" id="login"><label for="id">Código do lugar</label><input id="id" autocomplete="off" inputmode="latin">
<label for="k">Código do gerente</label><input id="k" type="password" autocomplete="off"><button id="entrar">Entrar</button><p class="err" id="e"></p></div>
<section id="painel" hidden><h2 id="nome"></h2><div class="row"><div class="card kpi"><span class="mut">No lugar agora</span><b id="agora">0</b></div>
<div class="card kpi"><span class="mut">Estão indo</span><b id="indo">0</b></div><div class="card kpi"><span class="mut">Pico médio de hoje</span><b id="pico">-</b></div></div>
<h2>Média de pessoas por hora</h2><div class="days" id="days" role="group" aria-label="Dia da semana"></div><div class="card"><svg id="chart" viewBox="0 0 720 240" role="img" aria-label="Média de pessoas por hora"></svg></div>
<h2>Dados do lugar</h2><div class="card"><label for="n">Nome no mapa</label><input id="n" maxlength="40"><button id="salvar">Salvar nome</button>
<button class="g" id="aqui">Usar minha posição atual como centro</button><p class="mut" id="ok"></p></div>
<p class="mut">Para o QR interno: no app, abra Radar, "Sou o lugar", toque em "Sou o gerente" e use estes mesmos códigos.</p></section>`, `
const $=(i)=>document.getElementById(i);const D=['Dom','Seg','Ter','Qua','Qui','Sex','Sáb'];let ID=sessionStorage.getItem('eo_id')||'',K=sessionStorage.getItem('eo_gk')||'',S=null,day=0;
async function load(){const r=await fetch('/v1/gerente/stats?id='+encodeURIComponent(ID),{headers:{'x-manager-key':K}});if(!r.ok){$('e').textContent='Código do lugar ou do gerente inválido.';return}
sessionStorage.setItem('eo_id',ID);sessionStorage.setItem('eo_gk',K);S=await r.json();$('login').hidden=true;$('painel').hidden=false;
$('nome').textContent=S.n;$('agora').textContent=S.agora;$('indo').textContent=S.indo;if(!$('n').value)$('n').value=S.n;
const today=S.dias[S.hoje].filter(v=>v!=null);$('pico').textContent=today.length?Math.round(Math.max(...today)):'-';if(!days.done){day=S.hoje;days()}draw()}
function days(){days.done=1;const g=$('days');g.innerHTML='';D.forEach((d,i)=>{const b=document.createElement('button');b.textContent=d;b.setAttribute('aria-pressed',i===day);b.onclick=()=>{day=i;days();draw()};g.append(b)})}
function draw(){const v=S.dias[day];const max=Math.max(1,...v.filter(x=>x!=null));const W=720,H=240,P=28,bw=(W-P)/24;let s='';
for(let h=0;h<24;h++){const x=P+h*bw;const val=v[h];const hh=val==null?0:(H-40)*(val/max);s+='<rect x="'+(x+2)+'" y="'+(H-22-hh)+'" width="'+(bw-4)+'" height="'+Math.max(hh,val==null?0:2)+'" rx="3" fill="'+(val==null?'#262932':'#00E676')+'"><title>'+h+'h: '+(val==null?'sem dados':val.toFixed(1)+' pessoas em média')+'</title></rect>';
if(h%3===0)s+='<text x="'+(x+bw/2)+'" y="'+(H-6)+'" fill="#A3AAB6" font-size="12" text-anchor="middle">'+h+'h</text>'}
s+='<text x="0" y="14" fill="#A3AAB6" font-size="12">'+Math.round(max)+'</text>';$('chart').innerHTML=s}
$('entrar').onclick=()=>{ID=$('id').value.trim();K=$('k').value.trim();load()};
$('salvar').onclick=async()=>{const r=await fetch('/v1/gerente/lugar?id='+encodeURIComponent(ID)+'&n='+encodeURIComponent($('n').value),{method:'POST',headers:{'x-manager-key':K}});$('ok').textContent=r.ok?'Salvo.':'Não salvou.';load()};
$('aqui').onclick=()=>{if(!navigator.geolocation){$('ok').textContent='Este navegador não dá a posição.';return}navigator.geolocation.getCurrentPosition(async(p)=>{const r=await fetch('/v1/gerente/lugar?id='+encodeURIComponent(ID)+'&lat='+p.coords.latitude+'&lng='+p.coords.longitude,{method:'POST',headers:{'x-manager-key':K}});$('ok').textContent=r.ok?'Centro atualizado.':'Não salvou.'},()=>{$('ok').textContent='Sem permissão de localização.'},{enableHighAccuracy:true})};
if(ID&&K)load();setInterval(()=>{if(S)load()},60000);`);

function panels({ places, json, bad, ipLimited }) {
  return (req, res, u) => {
    const q = Object.fromEntries(u.searchParams);
    const html = (h) => { res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store', 'x-frame-options': 'DENY' }); res.end(h); };
    if (req.method === 'GET' && u.pathname === '/v1/admin') return html(ADMIN);
    if (req.method === 'GET' && u.pathname === '/v1/gerente') return html(GERENTE);
    if (u.pathname.startsWith('/v1/admin/')) {
      if (!places.isAdmin(req.headers['x-admin-key'])) { if (ipLimited(req)) return bad(res, 429, 'devagar'); return bad(res, 403, 'chave'); }
      if (req.method === 'GET' && u.pathname === '/v1/admin/claims') return json(res, 200, places.claims());
      if (req.method === 'GET' && u.pathname === '/v1/admin/reports') return json(res, 200, places.reports());
      if (req.method === 'POST' && u.pathname === '/v1/admin/approve') { const r = places.approve(q.cid); places.save(); return r ? json(res, 200, r) : bad(res, 404); }
      if (req.method === 'POST' && u.pathname === '/v1/admin/reject') { const ok = places.reject(q.cid); places.save(); res.writeHead(ok ? 204 : 404); return res.end(); }
      return bad(res, 404);
    }
    if (u.pathname.startsWith('/v1/gerente/')) {
      if (!places.managerOk(q.id, req.headers['x-manager-key'])) { if (ipLimited(req)) return bad(res, 429, 'devagar'); return bad(res, 403, 'codigo'); }
      if (req.method === 'GET' && u.pathname === '/v1/gerente/stats') return json(res, 200, places.stats(q.id));
      if (req.method === 'POST' && u.pathname === '/v1/gerente/forma') { const c = places.shape(q.id, q.w, q.h, q.a); if (c === 204) places.save(); res.writeHead(c); return res.end(); }
      if (req.method === 'POST' && u.pathname === '/v1/gerente/lugar') { const c = places.rename(q.id, (q.n || '').trim(), parseFloat(q.lat), parseFloat(q.lng)); places.save(); res.writeHead(c); return res.end(); }
      return bad(res, 404);
    }
    return bad(res, 404);
  };
}

module.exports = { panels };
