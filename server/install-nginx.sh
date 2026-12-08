#!/usr/bin/env bash
# Instala o repasse do EsquemaOn numa VPS que JÁ usa nginx (como root):  bash install-nginx.sh [dominio]
# Não mexe nos seus sites: só acrescenta um arquivo novo no nginx e testa antes de recarregar.
set -euo pipefail
HOST="${1:-srv2189090.hstgr.cloud}"
RAW="https://raw.githubusercontent.com/leonardocorreiafotografo-dotcom/esquemaon/main/server/relay.js"
[ "$(id -u)" -eq 0 ] || { echo "Rode como root."; exit 1; }
command -v nginx >/dev/null || { echo "nginx não encontrado."; exit 1; }

export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y nodejs curl certbot python3-certbot-nginx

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
systemctl daemon-reload
systemctl enable --now esquemaon-relay

CONF=/etc/nginx/conf.d/esquemaon-relay.conf
cat > "$CONF" <<NGX
server {
    listen 80;
    listen [::]:80;
    server_name $HOST;
    location / {
        proxy_pass http://127.0.0.1:8787;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host \$host;
        proxy_buffering off;
        proxy_cache off;
        proxy_read_timeout 3600s;
        client_max_body_size 64k;
    }
}
NGX
if ! nginx -t; then rm -f "$CONF"; echo "Configuração do nginx inválida. Removi o arquivo novo; nada mudou."; exit 1; fi
systemctl reload nginx

certbot --nginx -d "$HOST" --non-interactive --agree-tos --register-unsafely-without-email --redirect
nginx -t && systemctl reload nginx
sleep 2
echo "---- teste ----"
curl -fsS "https://$HOST/health" && echo " <- repasse no ar em https://$HOST"
