#!/usr/bin/env bash
# Publica a página do EsquemaOn na VPS, na raiz do mesmo endereço do servidor de repasse.
# Seguro para rodar de novo: baixa a página de novo e só mexe no nginx se ainda não estiver configurado.
set -euo pipefail

RAW="https://raw.githubusercontent.com/leonardocorreiafotografo-dotcom/esquemaon/main/site/index.html"
DIR="/var/www/esquemaon"
SNIP="/etc/nginx/snippets/esquemaon-site.conf"
CONF="/etc/nginx/conf.d/esquemaon-relay.conf"

mkdir -p "$DIR" /etc/nginx/snippets
curl -fsSL "$RAW" -o "$DIR/index.html.new"
mv "$DIR/index.html.new" "$DIR/index.html"
chmod 755 "$DIR"; chmod 644 "$DIR/index.html"
printf 'User-agent: *\nAllow: /\n' > "$DIR/robots.txt"

cat > "$SNIP" <<'NGX'
# Página do EsquemaOn na raiz. As rotas /v1/ e /health do repasse continuam como estavam.
location = / { root /var/www/esquemaon; try_files /index.html =404; add_header Cache-Control "public, max-age=300"; }
location = /robots.txt { root /var/www/esquemaon; }
NGX

if [ ! -f "$CONF" ]; then echo "Não achei $CONF. Me mande esta mensagem."; exit 1; fi

if ! grep -q "esquemaon-site.conf" "$CONF"; then
  cp "$CONF" "$CONF.bak"
  python3 - "$CONF" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
blocks = []; i = 0
while True:
    m = re.search(r'\bserver\s*\{', s[i:])
    if not m: break
    start = i + m.start(); j = i + m.end(); depth = 1
    while depth and j < len(s):
        depth += {'{': 1, '}': -1}.get(s[j], 0); j += 1
    blocks.append((start, j)); i = j
if not blocks: sys.exit("nenhum bloco server encontrado")
tls = [b for b in blocks if re.search(r'listen\s+[^;]*443', s[b[0]:b[1]])]
chosen = tls or [b for b in blocks if 'server_name' in s[b[0]:b[1]]]
for st, en in sorted(chosen, reverse=True):
    s = s[:en - 1] + "    include /etc/nginx/snippets/esquemaon-site.conf;\n" + s[en - 1:]
open(p, 'w').write(s)
PY
fi

if nginx -t; then
  systemctl reload nginx
  echo "Pronto. Abra: https://srv2189090.hstgr.cloud/"
else
  [ -f "$CONF.bak" ] && cp "$CONF.bak" "$CONF" && echo "nginx recusou a mudança; voltei o arquivo anterior."
  nginx -t || true
  exit 1
fi
