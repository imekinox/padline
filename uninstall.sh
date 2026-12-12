#!/bin/bash
# Removes what install.sh put on the computer.
set -euo pipefail
systemctl --user disable --now padline-status.service 2>/dev/null || true
rm -f "$HOME/.local/bin/padline-status" "$HOME/.config/systemd/user/padline-status.service"
systemctl --user daemon-reload
sudo rm -rf /usr/local/lib/padline /etc/udev/rules.d/70-padline.rules
sudo udevadm control --reload
echo "Padline is removed from this computer."
