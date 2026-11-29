#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
EXAMPLES_DIR="$ROOT_DIR/modifiers-examples"
PACKAGES_DIR="$ROOT_DIR/server/plugins/FPixelCore/modifiers/packages"
REGISTRY_FILE="$ROOT_DIR/server/plugins/FPixelCore/modifiers/registry.json"

mkdir -p "$PACKAGES_DIR"

echo "Building C# Modifier Host..."
dotnet build "$ROOT_DIR/modifiers-host/FPixel.Modifiers.Host/FPixel.Modifiers.Host.csproj" -c Release

REGISTRY_ENTRIES=()

for dir in "$EXAMPLES_DIR"/*/; do
  [ -d "$dir" ] || continue
  [ -f "$dir/modifier.json" ] || continue

  csproj=$(find "$dir" -maxdepth 1 -name "*.csproj" | head -n 1)
  [ -n "$csproj" ] || continue

  echo "Building modifier in $dir..."
  dotnet build "$csproj" -c Release

  mod_id=$(python3 -c "import json; print(json.load(open('$dir/modifier.json'))['id'])")
  entry_asm=$(python3 -c "import json; print(json.load(open('$dir/modifier.json'))['entryAssembly'])")
  dll_path="$dir/bin/Release/net10.0/$entry_asm"

  if [ ! -f "$dll_path" ]; then
    echo "ERROR: Expected assembly not found: $dll_path"
    exit 1
  fi

  tmp_pkg=$(mktemp -d)
  cp "$dir/modifier.json" "$tmp_pkg/modifier.json"
  cp "$dll_path" "$tmp_pkg/$entry_asm"

  out_fpmod="$PACKAGES_DIR/${mod_id}.fpmod"
  rm -f "$out_fpmod"
  (cd "$tmp_pkg" && zip -q -r "$out_fpmod" .)
  rm -rf "$tmp_pkg"

  echo "Packaged: $out_fpmod"
  REGISTRY_ENTRIES+=("$dir/modifier.json")
done

python3 - "$REGISTRY_FILE" "${REGISTRY_ENTRIES[@]}" <<'PY'
import json, sys, os
reg_file = sys.argv[1]
manifests = []
for p in sys.argv[2:]:
    with open(p, 'r', encoding='utf-8') as f:
        m = json.load(f)
        m['packageFile'] = m['id'] + '.fpmod'
        manifests.append(m)

os.makedirs(os.path.dirname(reg_file), exist_ok=True)
manifests.sort(key=lambda m: (0 if m.get('id') in ('fpixel-fill', 'fpixel-empty') else 1, m.get('name', '')))
with open(reg_file, 'w', encoding='utf-8') as f:
    json.dump({"modifiers": manifests}, f, indent=2, ensure_ascii=False)
print(f"Updated registry: {reg_file} ({len(manifests)} modifiers)")
PY
