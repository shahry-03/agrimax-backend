#!/usr/bin/env bash
set -euo pipefail

# One-time bootstrap script for Ubuntu 22.04 / 24.04 EC2 instances.
# Installs Docker Engine + Docker Compose plugin, adds a 2 GB swapfile (if absent),
# and prepares /opt/agrimax for automated deployments.

APP_DIR="/opt/agrimax"
TARGET_USER="${SUDO_USER:-$USER}"

echo "==> Preparing EC2 host for AgriMax Backend..."

if ! command -v docker >/dev/null 2>&1; then
    echo "==> Installing Docker Engine and Docker Compose plugin..."
    sudo apt-get update -y
    sudo apt-get install -y ca-certificates curl gnupg
    sudo install -m 0755 -d /etc/apt/keyrings
    curl -fsSL https://download.docker.com/linux/ubuntu/gpg | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
    sudo chmod a+r /etc/apt/keyrings/docker.gpg

    # shellcheck disable=SC1091
    . /etc/os-release
    echo \
      "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu \
      ${VERSION_CODENAME} stable" | sudo tee /etc/apt/sources.list.d/docker.list >/dev/null

    sudo apt-get update -y
    sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
    sudo systemctl enable --now docker
else
    echo "==> Docker already installed: $(docker --version)"
fi

if ! id -nG "$TARGET_USER" | grep -qw docker; then
    echo "==> Adding $TARGET_USER to docker group..."
    sudo usermod -aG docker "$TARGET_USER"
fi

if [ -z "$(swapon --show --noheadings)" ] && [ ! -f /swapfile ]; then
    echo "==> Creating 2 GB swapfile for Free Tier memory headroom..."
    sudo fallocate -l 2G /swapfile
    sudo chmod 600 /swapfile
    sudo mkswap /swapfile
    sudo swapon /swapfile
    echo "/swapfile none swap sw 0 0" | sudo tee -a /etc/fstab >/dev/null
else
    echo "==> Swap already configured."
fi

echo "==> Creating $APP_DIR/deploy..."
sudo mkdir -p "$APP_DIR/deploy"
sudo chown -R "$TARGET_USER:$TARGET_USER" "$APP_DIR"

echo ""
echo "✅ EC2 bootstrap complete!"
echo ""
echo "Next steps:"
echo "  1. Log out and log back in (or run: newgrp docker) so group membership takes effect."
echo "  2. Create $APP_DIR/.env with your production environment variables (see .env.example)."
echo "  3. Trigger the GitHub Actions workflow (or run: docker compose -f $APP_DIR/docker-compose.prod.yml up -d)."
