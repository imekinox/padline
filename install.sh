#!/bin/bash
# Installs the computer side of Padline: the status service for your user, and
# a udev rule (needs sudo) that lets it write to the phone.
set -euo pipefail
cd "$(dirname "$0")/host"

command -v python3 >/dev/null || { echo "python3 is required" >&2; exit 1; }
command -v cava >/dev/null || echo "cava not found: everything works except the audio spectrum"

sudo install -Dm644 signature.bin /usr/local/lib/padline/signature.bin
sudo rm -f /usr/local/lib/padline/descriptor.bin
sudo install -Dm755 padline-match /usr/local/lib/padline/padline-match
sudo install -Dm644 70-padline.rules /etc/udev/rules.d/70-padline.rules
sudo udevadm control --reload
sudo udevadm trigger --subsystem-match=hidraw

install -Dm755 padline-status "$HOME/.local/bin/padline-status"
install -Dm644 padline-status.service "$HOME/.config/systemd/user/padline-status.service"
systemctl --user daemon-reload
systemctl --user enable --now padline-status.service
echo "Padline is installed. Open the app on the phone and pick this computer."
