#!/usr/bin/env bash
# Slår saman modul-CBOM-ar (cbom_*.json) til éin felles CBOM.
# Bruk: cbom-merge.sh <cbom-katalog> <ut-fil>
set -euo pipefail

DIR="${1:?cbom-katalog manglar}"
OUT="${2:?ut-fil manglar}"

shopt -s nullglob
FILES=("$DIR"/cbom_*.json)
[ ${#FILES[@]} -gt 0 ] || { echo "Ingen cbom_*.json i $DIR" >&2; exit 1; }

# Ta med modulen (subfolder) som property på kvar komponent, så ein ser kvar funnet kom frå
for f in "${FILES[@]}"; do
  jq --arg mod "$(jq -r '[.metadata.properties[]? | select(.name=="subfolder") | .value][0] // "ukjend"' "$f")" '
    (.components // []) | map(.properties = ((.properties // []) + [{"name":"module","value":$mod}]))
  ' "$f"
done | jq -s 'add' > "$OUT.components.tmp"

# Metadata frå CBOMkit sin samla cbom.json om han finst, elles frå første modul-fil
BASE="$DIR/cbom.json"; [ -f "$BASE" ] || BASE="${FILES[0]}"

# Same bom-ref frå fleire modular: slå saman module-property i staden for å miste opplysninga
jq -s --slurpfile comps "$OUT.components.tmp" '
  [ .[].dependencies[]? ] as $deps
  | .[0]
  | .components = (
    $comps[0] | group_by(."bom-ref" // (.type + ":" + .name))
    | map(
        . as $group
        | .[0] + {properties: ([.[].properties[]?] | unique)}
        | if any($group[]; .evidence.occurrences? != null)
          then .evidence.occurrences = ([$group[].evidence.occurrences[]?] | unique)
          else .
          end
      )
  )
  | .dependencies = (
      $deps | group_by(.ref)
      | map(
          . as $group
          | .[0]
          | if any($group[]; .dependsOn != null)
            then .dependsOn = ([$group[].dependsOn[]?] | unique)
            else .
            end
          | if any($group[]; .provides != null)
            then .provides = ([$group[].provides[]?] | unique)
            else .
            end
        )
    )
  | .metadata.properties = ([.metadata.properties[]? | select(.name != "subfolder")])
  | .serialNumber = ("urn:uuid:" + ($uuid))
' --arg uuid "$(uuidgen | tr 'A-Z' 'a-z')" "$BASE" "${FILES[@]}" > "$OUT.tmp"
mv "$OUT.tmp" "$OUT"
rm -f "$OUT.components.tmp"
echo "Felles CBOM: $(jq '.components | length' "$OUT") komponentar frå ${#FILES[@]} modular -> $OUT"
