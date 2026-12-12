#!/usr/bin/env bash
# Atualiza o servidor do EsquemaOn na VPS (repasse + lugares + painéis). Pode rodar de novo quando quiser.
set -euo pipefail
RAW="https://raw.githubusercontent.com/leonardocorreiafotografo-dotcom/esquemaon/main/server"
V="$(date +%s)"   # pula o cache do GitHub (até 5 min): sempre a versão que acabou de entrar no main
mkdir -p /opt/esquemaon
for f in relay.js places.js panels.js radar.js esquema.js grupos.js saidas.js apresenta.js contatos.js webpush.js accounts.js words.js dono.js dono.html qr.js; do
  curl -fsSL "$RAW/$f?v=$V" -o "/opt/esquemaon/$f.new"
  case "$f" in *.js) cp "/opt/esquemaon/$f.new" "/tmp/eo-check.js" && node --check /tmp/eo-check.js || { echo "Arquivo com erro: $f (nada foi trocado)"; rm -f /opt/esquemaon/*.new /tmp/eo-check.js; exit 1; } ;; esac
  mv "/opt/esquemaon/$f.new" "/opt/esquemaon/$f"
done
# o PWA (app instalável pelo navegador): https://srv2189090.hstgr.cloud/app/
mkdir -p /opt/esquemaon/pwa
for f in index.html convite.html demo.html sim.json face.js facefinder.bin manifest.webmanifest sw.js icon-192.png icon-512.png logo.png; do
  curl -fsSL "$RAW/pwa/$f?v=$V" -o "/opt/esquemaon/pwa/$f.new"
  mv "/opt/esquemaon/pwa/$f.new" "/opt/esquemaon/pwa/$f"
done
# pasta onde o servidor guarda lugares fixos, ondas e pedidos (nunca pessoas): /var/lib/esquemaon
mkdir -p /etc/systemd/system/esquemaon-relay.service.d
printf '[Service]\nStateDirectory=esquemaon\n' > /etc/systemd/system/esquemaon-relay.service.d/state.conf
systemctl daemon-reload
systemctl restart esquemaon-relay
sleep 2
if curl -fsS http://127.0.0.1:8787/health >/dev/null; then
  echo "Servidor atualizado e no ar."
  # A chave do painel não vai para o registro: vem de ADMIN_KEY (systemd) ou do arquivo abaixo (permissão 600).
  echo "Chave do painel de administração: sudo cat /var/lib/esquemaon/admin.key"
  echo "Painel: https://srv2189090.hstgr.cloud/v1/admin"
  echo "PWA (abrir no celular e instalar): https://srv2189090.hstgr.cloud/app/"
else
  echo "O servidor não respondeu. Veja: journalctl -u esquemaon-relay -n 30"
  exit 1
fi
