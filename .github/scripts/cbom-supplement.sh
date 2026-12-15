#!/usr/bin/env bash
# Supplement CBOMkit-CBOM med krypto som CBOMkit ikkje oppdagar (Nimbus JOSE, COSE) og krypto-bibliotek frå dependencies.
# Bruk: cbom-supplement.sh <app-katalog> <cbom-fil> [dependency-liste]
#   app-katalog       t.d. apps/eudiw-issuer-server
#   cbom-fil          CBOM frå CBOMkit som skal utvidast (blir laga om han ikkje finst)
#   dependency-liste  valfri fil frå `mvn dependency:list -DoutputFile=...`
set -euo pipefail

APP_DIR="${1:?app-katalog manglar}"
CBOM_FILE="${2:?cbom-fil manglar}"
DEP_LIST="${3:-}"

SRC="$APP_DIR/src/main"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# Algoritme-konstantar i kjeldekoden: <fil>:<linje>:<Type>.<NAVN>
# Nimbus JOSE (Java) og walt.id/COSE (Kotlin: MDocSigner.kt)
PATTERN='\b(JWSAlgorithm|JWEAlgorithm|EncryptionMethod|Curve|AlgorithmID|Cose\.Algorithm|Cose\.EllipticCurves|DigestAlgorithm|SignatureAlgorithm|EcCurve)\.[A-Z][A-Za-z0-9_]+'
if [ -d "$SRC" ]; then
  grep -rnoE --include='*.java' --include='*.kt' "$PATTERN" "$SRC" > "$WORK/hits.txt" || true
else
  : > "$WORK/hits.txt"
fi

# Algoritmar -> cryptographic-asset, ein komponent per namn med alle førekomstar som evidence
jq -R -s '
  split("\n") | map(select(length > 0) | split(":") | {file: .[0], line: (.[1] | tonumber), sym: .[2]})
  | group_by(.sym)
  | map({
      "type": "cryptographic-asset",
      "bom-ref": ("crypto/nimbus-cose/" + .[0].sym),
      "name": (.[0].sym | split(".") | last),
      "cryptoProperties": {"assetType": "algorithm"},
      "properties": [
        {"name": "detected-by", "value": "cbom-supplement.sh (kjeldekode-mønster, ikkje CBOMkit)"},
        {"name": "symbol", "value": .[0].sym}
      ],
      "evidence": {"occurrences": map({"location": .file, "line": .line})}
    })
' "$WORK/hits.txt" > "$WORK/algorithms.json"

# Krypto-bibliotek frå dependency-lista -> library
if [ -n "$DEP_LIST" ] && [ -f "$DEP_LIST" ]; then
  # linjer: "   group:artifact:type:version:scope"
  { grep -E '^[[:space:]]+[^: ]+:[^: ]+:[^: ]+:[^: ]+:[a-z]+' "$DEP_LIST" || [ "$?" -eq 1 ]; } \
    | sed -E 's/^[[:space:]]+//; s/ -- .*//' \
    | { grep -iE 'nimbus|bouncycastle|bcprov|bcpkix|bcutil|cose|upokecenter|waltid-(crypto|cose|mdoc|sdjwt)|cbor|jose|jwt|sd-jwt|security-crypto|spring-security-(oauth2|crypto)' || [ "$?" -eq 1 ]; } \
    | jq -R -s '
        split("\n") | map(select(length > 0) | split(":") | {g: .[0], a: .[1], v: .[3]})
        | unique_by(.g + ":" + .a)
        | map({
            "type": "library",
            "bom-ref": ("pkg:maven/" + .g + "/" + .a + "@" + .v),
            "group": .g, "name": .a, "version": .v,
            "purl": ("pkg:maven/" + .g + "/" + .a + "@" + .v),
            "properties": [{"name": "detected-by", "value": "cbom-supplement.sh (dependency:list)"}]
          })
      ' > "$WORK/libs.json"
else
  echo '[]' > "$WORK/libs.json"
fi

# Kopl algoritmar til biblioteket som leverer dei:
#  - property "library" på kvar algoritme (synleg i verktøy som viser properties)
#  - dependencies: biblioteket dependsOn algoritmane det leverer
# Mapping: symbol-prefiks -> regex mot "group:artifact" for biblioteket
jq -n --slurpfile alg "$WORK/algorithms.json" --slurpfile libs "$WORK/libs.json" '
  def rules: [
    {sym: "^(JWSAlgorithm|JWEAlgorithm|EncryptionMethod|Curve)\\.", lib: "^com\\.nimbusds:"},
    {sym: "^(Cose\\.|DigestAlgorithm\\.|SignatureAlgorithm\\.|EcCurve\\.)", lib: "^id\\.walt"},
    {sym: "^AlgorithmID\\.", lib: "cose|upokecenter"}
  ];
  def provides($lib; $a):
    ($a.properties | map(select(.name == "symbol").value)[0]) as $sym
    | any(rules[]; . as $r | ($sym | test($r.sym)) and (($lib.group + ":" + $lib.name) | test($r.lib)));
  ($libs[0]) as $L
  | ($alg[0] | map(. as $a | .properties += ([$L[] | select(provides(.; $a)) | {"name": "library", "value": (.name + "@" + .version)}]))) as $A
  | {algorithms: $A,
     dependencies: [$L[] | . as $l | {ref: ."bom-ref", dependsOn: [$A[] | select(provides($l; .)) | ."bom-ref"]} | select(.dependsOn | length > 0)]}
' > "$WORK/linked.json"
jq '.algorithms' "$WORK/linked.json" > "$WORK/algorithms.json"
jq '.dependencies' "$WORK/linked.json" > "$WORK/deps.json"

# Skjelett dersom CBOMkit ikkje laga fil
if [ ! -f "$CBOM_FILE" ]; then
  echo "NB: $CBOM_FILE finst ikkje, lagar ny CBOM"
  mkdir -p "$(dirname "$CBOM_FILE")"
  jq -n --arg ts "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg app "$APP_DIR" \
    '{bomFormat:"CycloneDX", specVersion:"1.6", version:1, metadata:{timestamp:$ts, properties:[{name:"subfolder", value:$app}]}, components:[], dependencies:[]}' > "$CBOM_FILE"
fi

# Slå saman; behald CBOMkit-komponentar ved lik bom-ref
jq --slurpfile alg "$WORK/algorithms.json" --slurpfile libs "$WORK/libs.json" --slurpfile deps "$WORK/deps.json" '
  .components = (((.components // []) + $alg[0] + $libs[0]) | unique_by(."bom-ref" // (.type + ":" + .name)))
  | .dependencies = (((.dependencies // []) + $deps[0]) | group_by(.ref)
      | map(.[0] + {dependsOn: ([.[].dependsOn[]?] | unique)}))
' "$CBOM_FILE" > "$WORK/merged.json"
mv "$WORK/merged.json" "$CBOM_FILE"

echo "Supplement: $(jq length "$WORK/algorithms.json") algoritmar, $(jq length "$WORK/libs.json") bibliotek -> $CBOM_FILE"
