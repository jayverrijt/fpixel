import { world, system, BlockPermutation } from "@minecraft/server";
import { ActionFormData } from "@minecraft/server-ui";

const undoHistory = new Map();

function sendHelp(player) {
  player.sendMessage("§6§l━━━━━━━━ FPixel Bedrock !frun Help ━━━━━━━━");
  player.sendMessage("§e!frun fill <startY> <endY> [blok] [all|safe|oneside]");
  player.sendMessage("§e!frun empty [startY endY] [all|liquid]");
  player.sendMessage("§e!frun undo §7- Maak laatste fill/empty ongedaan");
  player.sendMessage("§e!frun menu §7- Open Bedrock UI menu");
}

function parseY(token, playerY) {
  if (token === "~") return playerY;
  if (token.startsWith("~")) {
    const off = parseInt(token.slice(1), 10);
    return Number.isNaN(off) ? null : playerY + off;
  }
  const n = parseInt(token, 10);
  return Number.isNaN(n) ? null : n;
}

function normalizeBlock(name) {
  const clean = name.trim().toLowerCase();
  return clean.includes(":") ? clean : `minecraft:${clean}`;
}

function isReplaceable(typeId) {
  return (
    typeId === "minecraft:air" ||
    typeId === "minecraft:water" ||
    typeId === "minecraft:flowing_water" ||
    typeId === "minecraft:lava" ||
    typeId === "minecraft:flowing_lava" ||
    typeId === "minecraft:short_grass" ||
    typeId === "minecraft:tall_grass"
  );
}

function handleFill(player, args) {
  if (args.length < 2) {
    player.sendMessage("§c§lCHUNK §8» §cGebruik: §e!frun fill <startY> <endY> [blok] [all|safe|oneside]");
    return;
  }
  const playerY = Math.floor(player.location.y);
  const fromY = parseY(args[0], playerY);
  const toY = parseY(args[1], playerY);
  if (fromY === null || toY === null) {
    player.sendMessage("§c§lCHUNK §8» §cOngeldige Y-waarden! startY en endY zijn verplicht.");
    return;
  }

  const minY = Math.max(-64, Math.min(fromY, toY));
  const maxY = Math.min(319, Math.max(fromY, toY));
  let material = "minecraft:stone";
  let mode = "all";

  for (let i = 2; i < args.length; i++) {
    const a = args[i].toLowerCase();
    if (a === "all" || a === "safe" || a === "oneside") mode = a;
    else material = normalizeBlock(args[i]);
  }

  let perm;
  try {
    perm = BlockPermutation.resolve(material);
  } catch {
    player.sendMessage(`§cOnbekend blok: ${material}`);
    return;
  }

  const dim = player.dimension;
  const chunkX = Math.floor(player.location.x) >> 4;
  const chunkZ = Math.floor(player.location.z) >> 4;
  const minX = chunkX << 4;
  const maxX = minX + 15;
  const minZ = chunkZ << 4;
  const maxZ = minZ + 15;
  const snapshots = [];
  let count = 0;

  if (mode === "oneside") {
    const seedX = Math.max(minX, Math.min(maxX, Math.floor(player.location.x)));
    const seedZ = Math.max(minZ, Math.min(maxZ, Math.floor(player.location.z)));
    for (let y = minY; y <= maxY; y++) {
      const visited = new Set();
      const queue = [[seedX, seedZ]];
      visited.add(`${seedX},${seedZ}`);
      while (queue.length > 0) {
        const [cx, cz] = queue.shift();
        const block = dim.getBlock({ x: cx, y, z: cz });
        if (!block || block.typeId === "minecraft:bedrock") continue;
        if (!isReplaceable(block.typeId) && (cx !== seedX || cz !== seedZ)) continue;

        snapshots.push({ loc: { x: cx, y, z: cz }, perm: block.permutation });
        block.setPermutation(perm);
        count++;

        for (const [nx, nz] of [[cx + 1, cz], [cx - 1, cz], [cx, cz + 1], [cx, cz - 1]]) {
          if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
          const k = `${nx},${nz}`;
          if (visited.has(k)) continue;
          visited.add(k);
          const nb = dim.getBlock({ x: nx, y, z: nz });
          if (nb && isReplaceable(nb.typeId)) queue.push([nx, nz]);
        }
      }
    }
  } else {
    const safeMode = mode === "safe";
    for (let x = minX; x <= maxX; x++) {
      for (let z = minZ; z <= maxZ; z++) {
        for (let y = minY; y <= maxY; y++) {
          const block = dim.getBlock({ x, y, z });
          if (!block || block.typeId === "minecraft:bedrock") continue;
          if (safeMode && !isReplaceable(block.typeId)) continue;
          if (block.typeId !== material) {
            snapshots.push({ loc: { x, y, z }, perm: block.permutation });
            block.setPermutation(perm);
            count++;
          }
        }
      }
    }
  }

  undoHistory.set(player.id, { dim, snapshots });
  player.sendMessage(`§a§lCHUNK §8» §aChunk [${chunkX}, ${chunkZ}] gevuld met §e${material}§a (${count} blokken)!`);
}

function handleEmpty(player, args) {
  const playerY = Math.floor(player.location.y);
  let argIdx = 0;
  let fromY = -64;
  let toY = 319;

  if (args.length >= 2) {
    const p1 = parseY(args[0], playerY);
    const p2 = parseY(args[1], playerY);
    if (p1 !== null && p2 !== null) {
      fromY = p1;
      toY = p2;
      argIdx = 2;
    }
  }

  const minY = Math.max(-64, Math.min(fromY, toY));
  const maxY = Math.min(319, Math.max(fromY, toY));
  const mode = argIdx < args.length ? args[argIdx].toLowerCase() : "all";
  const liquidOnly = mode === "liquid";

  const dim = player.dimension;
  const chunkX = Math.floor(player.location.x) >> 4;
  const chunkZ = Math.floor(player.location.z) >> 4;
  const minX = chunkX << 4;
  const minZ = chunkZ << 4;
  const airPerm = BlockPermutation.resolve("minecraft:air");
  const snapshots = [];
  let count = 0;

  for (let x = minX; x < minX + 16; x++) {
    for (let z = minZ; z < minZ + 16; z++) {
      for (let y = minY; y <= maxY; y++) {
        const block = dim.getBlock({ x, y, z });
        if (!block || block.typeId === "minecraft:air" || block.typeId === "minecraft:bedrock") continue;
        if (liquidOnly && !block.typeId.includes("water") && !block.typeId.includes("lava")) continue;
        snapshots.push({ loc: { x, y, z }, perm: block.permutation });
        block.setPermutation(airPerm);
        count++;
      }
    }
  }

  undoHistory.set(player.id, { dim, snapshots });
  player.sendMessage(`§a§lCHUNK §8» §aChunk [${chunkX}, ${chunkZ}] leeggemaakt (${count} blokken verwijderd)!`);
}

function handleUndo(player) {
  const entry = undoHistory.get(player.id);
  if (!entry || entry.snapshots.length === 0) {
    player.sendMessage("§c§lCHUNK §8» §cGeen actie om ongedaan te maken.");
    return;
  }
  undoHistory.delete(player.id);
  for (const s of entry.snapshots) {
    const b = entry.dim.getBlock(s.loc);
    if (b) b.setPermutation(s.perm);
  }
  player.sendMessage(`§a§lCHUNK §8» §a${entry.snapshots.length} blokken hersteld!`);
}

function openBedrockMenu(player) {
  const form = new ActionFormData()
    .title("FPixel Bedrock Loader")
    .body("Kies een snelle chunk actie:")
    .button("Fill Stone Floor (Y-1)")
    .button("Empty Hele Chunk")
    .button("Undo Laatste Actie");

  form.show(player).then((res) => {
    if (res.canceled) return;
    if (res.selection === 0) handleFill(player, ["~-1", "~-1", "stone", "all"]);
    if (res.selection === 1) handleEmpty(player, []);
    if (res.selection === 2) handleUndo(player);
  });
}

function dispatch(player, parts) {
  if (parts.length === 0) {
    sendHelp(player);
    return;
  }
  const sub = parts[0].toLowerCase();
  const args = parts.slice(1);
  if (sub === "fill") handleFill(player, args);
  else if (sub === "empty") handleEmpty(player, args);
  else if (sub === "undo") handleUndo(player);
  else if (sub === "menu") openBedrockMenu(player);
  else sendHelp(player);
}

try {
  world.afterEvents.playerSpawn.subscribe((ev) => {
    if (ev.initialSpawn) {
      ev.player.sendMessage("§a[FPixel Bedrock Loader v1.0.2] Actief! Typ §e!frun§a, §e/frun§a of §e/scriptevent fpixel:run");
    }
  });
} catch {}

try {
  if (system.beforeEvents?.startup) {
    system.beforeEvents.startup.subscribe((ev) => {
      try {
        ev.customCommandRegistry.registerCommand(
          {
            name: "fpixel:frun",
            description: "FPixel Bedrock Modifier command",
            permissionLevel: 0
          },
          (origin) => {
            const player = origin.sourceEntity;
            if (player) system.run(() => openBedrockMenu(player));
            return { status: 0 };
          }
        );
      } catch {}
    });
  }
} catch {}

try {
  world.beforeEvents.chatSend.subscribe((ev) => {
    const msg = ev.message.trim();
    if (!msg.startsWith("!frun")) return;
    ev.cancel = true;
    const parts = msg.slice(5).trim().split(/\s+/).filter(Boolean);
    system.run(() => dispatch(ev.sender, parts));
  });
} catch {}

system.afterEvents.scriptEventReceive.subscribe((ev) => {
  if (ev.id !== "fpixel:run" || !ev.sourceEntity) return;
  const parts = (ev.message || "").trim().split(/\s+/).filter(Boolean);
  dispatch(ev.sourceEntity, parts);
});
