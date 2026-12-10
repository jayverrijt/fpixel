#!/usr/bin/env bash
set -euo pipefail

BASE_DIR="${BASE_DIR:-/home/jayv/fpixel}"
SERVER_DIR="${SERVER_DIR:-$BASE_DIR/server}"
SCRIPTS_DIR="${BASE_DIR}/scripts"

echo "=========================================="
echo " Starting FPixel Automated Deploy"
echo " Date: $(date)"
echo " Base Dir: ${BASE_DIR}"
echo "=========================================="

# 1. Run automated backup before modifying anything
if [ -f "${SCRIPTS_DIR}/backup.sh" ]; then
  echo ">>> [1/5] Running Pre-Deploy Backup..."
  bash "${SCRIPTS_DIR}/backup.sh"
else
  echo ">>> [1/5] backup.sh not found, skipping pre-deploy backup."
fi

# 2. Update repository to latest origin/main
echo ">>> [2/5] Updating repository from origin/main..."
# Preserve persistent runtime files
if [ -f "${SERVER_DIR}/plugins/FPixelCore/player_worlds.json" ]; then
  cp "${SERVER_DIR}/plugins/FPixelCore/player_worlds.json" /tmp/player_worlds.json.bak 2>/dev/null || true
fi
if [ -f "${SERVER_DIR}/plugins/FPixelCore/ranks.yml" ]; then
  cp "${SERVER_DIR}/plugins/FPixelCore/ranks.yml" /tmp/ranks.yml.bak 2>/dev/null || true
fi
if [ -f "${SERVER_DIR}/plugins/FPixelCore/custom_maps.json" ]; then
  cp "${SERVER_DIR}/plugins/FPixelCore/custom_maps.json" /tmp/custom_maps.json.bak 2>/dev/null || true
fi
if [ -d "${SERVER_DIR}/plugins/FPixelCore/survival_data" ]; then
  mkdir -p /tmp/survival_data_persist
  cp -rf "${SERVER_DIR}/plugins/FPixelCore/survival_data/"* /tmp/survival_data_persist/ 2>/dev/null || true
fi
cd "${BASE_DIR}"
git fetch origin main
git reset --hard origin/main
mkdir -p "${SERVER_DIR}/plugins/FPixelCore"
if [ -f /tmp/player_worlds.json.bak ]; then
  cp -f /tmp/player_worlds.json.bak "${SERVER_DIR}/plugins/FPixelCore/player_worlds.json" 2>/dev/null || true
  rm -f /tmp/player_worlds.json.bak
fi
if [ -f /tmp/ranks.yml.bak ]; then
  cp -f /tmp/ranks.yml.bak "${SERVER_DIR}/plugins/FPixelCore/ranks.yml" 2>/dev/null || true
  rm -f /tmp/ranks.yml.bak
fi
if [ -f /tmp/custom_maps.json.bak ]; then
  cp -f /tmp/custom_maps.json.bak "${SERVER_DIR}/plugins/FPixelCore/custom_maps.json" 2>/dev/null || true
  rm -f /tmp/custom_maps.json.bak
fi
if [ -d /tmp/survival_data_persist ]; then
  mkdir -p "${SERVER_DIR}/plugins/FPixelCore/survival_data"
  cp -rf /tmp/survival_data_persist/* "${SERVER_DIR}/plugins/FPixelCore/survival_data/" 2>/dev/null || true
  rm -rf /tmp/survival_data_persist
fi

# 3. Ensure essential runtime jars are present
echo ">>> [3/5] Verifying runtime dependencies..."
mkdir -p "${SERVER_DIR}/plugins"

# Check paper.jar
if [ ! -f "${SERVER_DIR}/paper.jar" ] || [ $(stat -c%s "${SERVER_DIR}/paper.jar" 2>/dev/null || echo 0) -lt 40000000 ]; then
  if [ -f "/home/jayv/fpixel-af2727b702412a9bbd1b5ac3af6817f9107ac91b/survival/paper.jar" ]; then
    echo "Copying bootstrap paper.jar from fpixel-af2727b702412a9bbd1b5ac3af6817f9107ac91b/survival..."
    cp "/home/jayv/fpixel-af2727b702412a9bbd1b5ac3af6817f9107ac91b/survival/paper.jar" "${SERVER_DIR}/paper.jar"
  elif [ -f "/shared/fpixel/survival/paper.jar" ]; then
    echo "Copying bootstrap paper.jar from /shared/fpixel/survival..."
    cp "/shared/fpixel/survival/paper.jar" "${SERVER_DIR}/paper.jar"
  else
    echo "Downloading Paper 26.3 build 227..."
    curl -sSL "https://fill-data.papermc.io/v1/objects/416b7d105b1d0192df4afa4b29d2800d9dbeda092a82fbc5b511248a54adde15/paper-26.3-227.jar" -o "${SERVER_DIR}/paper.jar" || true
  fi
fi

# Download/update Geyser-Spigot.jar safely
echo "Updating Geyser-Spigot.jar to latest build..."
if curl -sSL "https://download.geysermc.org/v2/projects/geyser/versions/latest/builds/latest/downloads/spigot" -o "${SERVER_DIR}/plugins/Geyser-Spigot.jar.tmp" && [ $(stat -c%s "${SERVER_DIR}/plugins/Geyser-Spigot.jar.tmp" 2>/dev/null || echo 0) -gt 5000000 ]; then
  mv -f "${SERVER_DIR}/plugins/Geyser-Spigot.jar.tmp" "${SERVER_DIR}/plugins/Geyser-Spigot.jar"
  echo "  -> Geyser-Spigot.jar updated successfully."
else
  rm -f "${SERVER_DIR}/plugins/Geyser-Spigot.jar.tmp"
  echo "  -> Warning: Geyser download failed, keeping existing jar."
fi

# Ensure dual transport (both RakNet UDP 19132 and NetherNet WebRTC UDP 19133) is enabled in Geyser config
if [ -f "${SERVER_DIR}/plugins/Geyser-Spigot/config.yml" ]; then
  sed -i 's/transport: nethernet/transport: both/' "${SERVER_DIR}/plugins/Geyser-Spigot/config.yml" || true
  sed -i 's/transport: raknet/transport: both/' "${SERVER_DIR}/plugins/Geyser-Spigot/config.yml" || true
  sed -i 's/webrtc-port: 0/webrtc-port: 19133/' "${SERVER_DIR}/plugins/Geyser-Spigot/config.yml" || true
  sed -i 's/mtu: 1400/mtu: 1200/' "${SERVER_DIR}/plugins/Geyser-Spigot/config.yml" || true
  sed -i 's/assisted-joins: false/assisted-joins: true/' "${SERVER_DIR}/plugins/Geyser-Spigot/config.yml" || true
fi

# Download/update floodgate-spigot.jar safely
echo "Updating floodgate-spigot.jar to latest build..."
if curl -sSL "https://download.geysermc.org/v2/projects/floodgate/versions/latest/builds/latest/downloads/spigot" -o "${SERVER_DIR}/plugins/floodgate-spigot.jar.tmp" && [ $(stat -c%s "${SERVER_DIR}/plugins/floodgate-spigot.jar.tmp" 2>/dev/null || echo 0) -gt 1000000 ]; then
  mv -f "${SERVER_DIR}/plugins/floodgate-spigot.jar.tmp" "${SERVER_DIR}/plugins/floodgate-spigot.jar"
  echo "  -> floodgate-spigot.jar updated successfully."
else
  rm -f "${SERVER_DIR}/plugins/floodgate-spigot.jar.tmp"
  if [ ! -f "${SERVER_DIR}/plugins/floodgate-spigot.jar" ] && [ -f "/shared/fpixel/survival/plugins/floodgate.jar" ]; then
    cp "/shared/fpixel/survival/plugins/floodgate.jar" "${SERVER_DIR}/plugins/floodgate-spigot.jar"
  fi
fi

# Ensure latest Survival World dimension is present from daily_backups
if [ ! -d "${SERVER_DIR}/survival/region" ] && [ ! -d "${SERVER_DIR}/world/dimensions/minecraft/survival/region" ]; then
  echo ">>> Restoring latest survival world dimension from daily_backups..."
  git fetch origin daily_backups 2>/dev/null || git fetch origin backups_survival 2>/dev/null || true
  mkdir -p /tmp/survival_restore_deploy
  (git archive origin/daily_backups 2>/dev/null || git archive origin/backups_survival 2>/dev/null) | tar -x -C /tmp/survival_restore_deploy 2>/dev/null || true
  if [ -d /tmp/survival_restore_deploy/dimensions/minecraft/survival ]; then
    mkdir -p "${SERVER_DIR}/survival"
    cp -a /tmp/survival_restore_deploy/dimensions/minecraft/survival/* "${SERVER_DIR}/survival/"
    if [ -f /tmp/survival_restore_deploy/world/level.dat ]; then
      cp -a /tmp/survival_restore_deploy/world/level.dat "${SERVER_DIR}/survival/"
    fi
    mkdir -p "${SERVER_DIR}/world/dimensions/minecraft/survival"
    cp -a /tmp/survival_restore_deploy/dimensions/minecraft/survival/* "${SERVER_DIR}/world/dimensions/minecraft/survival/"
    mkdir -p "${SERVER_DIR}/plugins/FPixelCore/survival_data"
    cp -a /tmp/survival_restore_deploy/plugins/FPixelCore/survival_data/* "${SERVER_DIR}/plugins/FPixelCore/survival_data/" 2>/dev/null || true
    echo "  -> Latest survival backup successfully deployed to server/survival."
  fi
  rm -rf /tmp/survival_restore_deploy
fi

# 4. Set execution permissions
echo ">>> [4/6] Setting permissions..."
chmod +x "${BASE_DIR}"/scripts/*.sh "${SERVER_DIR}"/start.sh "${BASE_DIR}"/plugin/gradlew 2>/dev/null || true

# 5. Build and launch Docker containers (Minecraft + Web Stats)
echo ">>> [5/6] Deploying Docker services (Minecraft + Web Stats)..."
# Stop legacy screen session if active to avoid port conflict
if screen -list | grep -q "\.fpixel[[:space:]]"; then
  echo "Gracefully stopping legacy screen session 'fpixel'..."
  screen -S fpixel -X stuff "stop\n" 2>/dev/null || true
  sleep 4
  screen -S fpixel -X quit 2>/dev/null || true
fi

cd "${BASE_DIR}"

# Gracefully stop running containers so PaperMC saves and releases memory/locks cleanly
echo "Gracefully stopping active Docker services for reload..."
docker compose down -t 35 || true

# Restore genuine live survival profiles from pre-deploy backup snapshot if available
mkdir -p "${SERVER_DIR}/plugins/FPixelCore/survival_data"
chmod -R u+rwX "${SERVER_DIR}/plugins/FPixelCore" 2>/dev/null || true
for SNAPSHOT in /home/jayv/backups/fpixel_backup_20261115_192238.tar.gz $(ls -t /home/jayv/backups/fpixel_backup_*.tar.gz 2>/dev/null); do
  if [ -f "${SNAPSHOT}" ]; then
    if tar -tzf "${SNAPSHOT}" 2>/dev/null | grep -q "server/plugins/FPixelCore/survival_data/.*\.yml"; then
      echo ">>> Restoring authentic survival profiles from backup snapshot: ${SNAPSHOT}..."
      mkdir -p /tmp/survival_snap_restore
      tar -xzf "${SNAPSHOT}" -C /tmp/survival_snap_restore "server/plugins/FPixelCore/survival_data" 2>/dev/null || true
      if [ -d "/tmp/survival_snap_restore/server/plugins/FPixelCore/survival_data" ]; then
        cp -rf /tmp/survival_snap_restore/server/plugins/FPixelCore/survival_data/* "${SERVER_DIR}/plugins/FPixelCore/survival_data/" 2>/dev/null || true
        rm -rf /tmp/survival_snap_restore
        echo "  -> Authentic player survival inventories restored successfully from backup!"
        break
      fi
      rm -rf /tmp/survival_snap_restore
    fi
  fi
done

# Initialize survival profiles from seed ONLY if survival_data directory has no existing yaml profiles!
if [ -d "${BASE_DIR}/server/survival_data_seed" ]; then
  if [ -z "$(ls -A "${SERVER_DIR}/plugins/FPixelCore/survival_data"/*.yml 2>/dev/null)" ]; then
    echo ">>> Initializing empty survival_data from server/survival_data_seed..."
    cp -rn "${BASE_DIR}/server/survival_data_seed/"* "${SERVER_DIR}/plugins/FPixelCore/survival_data/" 2>/dev/null || true
  else
    echo ">>> Preserved live survival_data profiles (not overwriting with static seed)."
  fi
fi

# Clean up stale session.locks
rm -f "${SERVER_DIR}"/world/session.lock "${SERVER_DIR}"/survival/session.lock "${SERVER_DIR}"/arenas/session.lock "${SERVER_DIR}"/world/dimensions/minecraft/survival/session.lock "${SERVER_DIR}"/Urban/session.lock "${SERVER_DIR}"/Galaxy/session.lock 2>/dev/null || true

docker compose build
docker compose up -d --force-recreate --remove-orphans

echo ">>> [6/6] Verifying service initialization..."
sleep 8
docker compose ps
echo "--- Recent Minecraft Container Logs ---"
docker compose logs --tail=100 minecraft || true
echo "--- Recent Web Container Logs ---"
docker compose logs --tail=30 fpixel-web || true

if command -v nc >/dev/null 2>&1 && nc -z -w 3 127.0.0.1 25565 2>/dev/null; then
  echo ">>> [SUCCESS] Minecraft server is live and listening on port 25565!"
else
  echo ">>> [INFO] Minecraft server container is running; PaperMC is completing initialization."
fi

# 6. Run post-deploy backup confirmation
if [ -f "${SCRIPTS_DIR}/backup.sh" ]; then
  echo ">>> Running Post-Deploy Backup Snapshot..."
  bash "${SCRIPTS_DIR}/backup.sh"
fi

echo "=========================================="
echo " FPixel Deploy Completed Successfully! "
echo "=========================================="
