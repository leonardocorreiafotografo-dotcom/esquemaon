#!/usr/bin/env bash
# Instala o repasse do EsquemaOn numa VPS Ubuntu (como root):  bash install.sh [dominio]
# Padrão: srv2189090.hstgr.cloud. Usa Caddy para o HTTPS (certificado automático).
set -euo pipefail
HOST="${1:-srv2189090.hstgr.cloud}"
RAW="https://raw.githubusercontent.com/leonardocorreiafotografo-dotcom/esquemaon/main/server/relay.js"
[ "$(id -u)" -eq 0 ] || { echo "Rode como root."; exit 1; }

# portas 80/443 precisam estar livres (ou já ser do Caddy)
for p in 80 443; do
  if ss -ltnp "sport = :$p" 2>/dev/null | grep -v caddy | grep -q LISTEN; then
    echo "A porta $p já está em uso por outro programa. Nada foi alterado."; ss -ltnp "sport = :$p"; exit 1
  fi
done

export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y nodejs curl gnupg debian-keyring debian-archive-keyring apt-transport-https ca-certificates
if ! command -v caddy >/dev/null; then
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' | gpg --dearmor -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' | tee /etc/apt/sources.list.d/caddy-stable.list >/dev/null
  apt-get update -y && apt-get install -y caddy
fi

mkdir -p /opt/esquemaon
curl -fsSL "$RAW" -o /opt/esquemaon/relay.js
node --check /opt/esquemaon/relay.js

cat > /etc/systemd/system/esquemaon-relay.service <<UNIT
[Unit]
Description=Repasse do EsquemaOn
After=network.target
[Service]
ExecStart=/usr/bin/node /opt/esquemaon/relay.js
Environment=PORT=8787 HOST=127.0.0.1
Restart=always
RestartSec=2
DynamicUser=yes
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
[Install]
WantedBy=multi-user.target
UNIT

BLOCK="$HOST {
    reverse_proxy 127.0.0.1:8787 {
        flush_interval -1
    }
}"
if [ -s /etc/caddy/Caddyfile ] && ! grep -q "reverse_proxy 127.0.0.1:8787" /etc/caddy/Caddyfile && ! grep -q "^:80" /etc/caddy/Caddyfile; then
  printf '\n%s\n' "$BLOCK" >> /etc/caddy/Caddyfile      # já havia sites: só acrescenta
else
  printf '%s\n' "$BLOCK" > /etc/caddy/Caddyfile
fi

if command -v ufw >/dev/null && ufw status | grep -q "Status: active"; then ufw allow 80/tcp; ufw allow 443/tcp; fi
systemctl daemon-reload
systemctl enable --now esquemaon-relay
systemctl restart caddy
sleep 6
echo "---- teste ----"
curl -fsS "https://$HOST/health" && echo " <- repasse no ar em https://$HOST"
