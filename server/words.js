'use strict';
/*
 * Nome de lugar: poucas palavras, sem palavrão, sem contato (telefone, e-mail, link).
 * É um filtro básico e honesto: pega o comum (letras trocadas por números, acentos, letras separadas),
 * mas não é perfeito. Quem vê um nome ruim denuncia, e o dono do app pode corrigir.
 */
const LEET = { 0: 'o', 1: 'i', 3: 'e', 4: 'a', 5: 's', 7: 't', 8: 'b', '@': 'a', $: 's', '!': 'i', '€': 'e' };

// palavras inteiras (depois de tirar acento e trocar números por letras)
const EXACT = new Set(`puta puto putas putos putinha putinhas putaria putarias pqp vsf tnc fdp krl prr
cu cus cuzao cuzinho cuzona cuceta bosta merda merdas merdinha porra porras caralho caralhos carai crl
foda foder fodase fodasse fodido fodida fodidos fodeu fodendo fodemos fodelhao piru piroca pirocas
buceta bucetas boceta xoxota xota xereca ppk perereca siririca punheta punheteiro bronha bunda bundas peitao tetas peitos
viado viada viados viadinho viadao bicha bichas veado veadinho sapatao sapatona traveco bixa boiola baitola
retardado retardada mongol mongoloide aleijado crioulo escravo
estupro estuprador estuprar pedofilo pedofila pedofilia novinha novinhas lolita ninfeta
sexo suruba orgia porno pornografia nude nudes bordel puteiro prostibulo prostituta prostituto garotadeprograma
cocaina crack heroina maconha
nazi nazista nazismo hitler kkk fascista
vsfd`.split(/\s+/).filter(Boolean));

// começos de palavra (pega variações: "caralhudo", "buceton", "merdeiro")
const PREFIX = ['caralh', 'bucet', 'xoxot', 'piroc', 'punhet', 'siriric', 'merdei', 'putari', 'putinh', 'putaq', 'fodas', 'fodid', 'cuzao', 'estupr', 'pedofil', 'nazis', 'hitler', 'prostitu', 'vadia', 'vagabund', 'arrombad', 'desgraca', 'otario', 'babaca', 'idiota', 'imbecil', 'cretino', 'filhodaputa', 'filhadaputa', 'putaquepariu'];

// trechos que não podem aparecer nem grudados em outra palavra (só os bem raros, para não barrar nome bom)
const INSIDE = ['caralho', 'buceta', 'xoxota', 'punheta', 'siririca', 'putaquepariu', 'filhodaputa', 'hitler', 'nazista', 'estupro', 'pedofil'];

const fold = (s) => String(s).normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
const leet = (s) => s.replace(/[0134578@$!€]/g, (c) => LEET[c]);
const squash = (s) => s.replace(/(.)\1{2,}/g, '$1$1');        // "putaaaa" -> "putaa"
const dedupe = (s) => s.replace(/(.)\1+/g, '$1');             // "puttta" -> "puta"

/** Tem palavra proibida? Olha o texto de três jeitos: palavra por palavra, letras separadas ("p u t a") e tudo junto. */
function rude(text) {
  const base = fold(text);
  const forms = [leet(base), base];
  for (const f of forms) {
    const toks = f.split(/[^a-z]+/).filter(Boolean);
    const spaced = []; let run = '';
    for (const t of toks) { if (t.length === 1) run += t; else { if (run.length > 1) spaced.push(run); run = ''; } }
    if (run.length > 1) spaced.push(run);
    for (const w of [...toks, ...spaced]) {
      for (const v of [w, squash(w), dedupe(w)]) {
        if (EXACT.has(v)) return true;
        if (v.length >= 5 && PREFIX.some((p) => v.startsWith(p))) return true;
      }
    }
    const joined = dedupe(f.replace(/[^a-z]/g, ''));
    if (INSIDE.some((w) => joined.includes(dedupe(w)))) return true;
  }
  return false;
}

/** Limpa e confere o nome de um lugar. Devolve { ok, name } ou { ok:false, why }. */
function cleanName(raw, maxWords = 3) {
  const name = String(raw == null ? '' : raw).replace(/[\u0000-\u001f\u007f-\u009f​-‏‪-‮⁦-⁩]/g, '').replace(/\s+/g, ' ').trim();
  if (name.length < 2) return { ok: false, why: 'curto' };
  if (name.length > 40) return { ok: false, why: 'longo' };
  const words = name.split(' ');
  if (words.length > maxWords) return { ok: false, why: 'palavras' };
  if (words.some((w) => w.length > 20)) return { ok: false, why: 'longo' };
  if (!/^[\p{L}\p{N}][\p{L}\p{N} '&.\-]*$/u.test(name)) return { ok: false, why: 'caracteres' };
  if (/[a-z0-9]\.[a-z]{2,}/i.test(name) || /https?|www\.|\.com|\.br\b/i.test(name)) return { ok: false, why: 'contato' };    // link
  if (/\d[\s.\-]*\d[\s.\-]*\d[\s.\-]*\d[\s.\-]*\d/.test(name)) return { ok: false, why: 'contato' };                      // telefone
  if (!/\p{L}/u.test(name)) return { ok: false, why: 'caracteres' };
  if (rude(name)) return { ok: false, why: 'impropria' };
  return { ok: true, name };
}

const WHY = {
  curto: 'O nome é curto demais.', longo: 'O nome é longo demais.', palavras: 'Use no máximo 3 palavras.',
  caracteres: 'Use só letras e números.', contato: 'Não vale telefone, e-mail nem link.', impropria: 'Esse nome não é aceito.',
};

module.exports = { cleanName, rude, WHY };
