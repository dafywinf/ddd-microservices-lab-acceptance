#!/usr/bin/env bash
# Builds acceptance-testing-pattern.pdf from the Markdown next to it.
# Needs pandoc and Google Chrome. Mermaid diagrams render in headless Chrome via mermaid.js from jsDelivr, so the
# build needs network access. GitHub renders the same Markdown (and its diagrams) natively.
set -euo pipefail
cd "$(dirname "$0")"
NAME=acceptance-testing-pattern
CHROME="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
# KEEP_DIR=<dir> keeps the intermediate HTML there, for debugging a diagram
if [[ -n "${KEEP_DIR:-}" ]]; then OUT="$KEEP_DIR"; mkdir -p "$OUT"; else OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT; fi

cat > "$OUT/mermaid.html" <<'HTML'
<script src="https://cdn.jsdelivr.net/npm/mermaid@11.4.1/dist/mermaid.min.js"></script>
<script>
  mermaid.initialize({ startOnLoad: false, theme: "neutral", securityLevel: "loose",
                       flowchart: { htmlLabels: true, useMaxWidth: true }, sequence: { useMaxWidth: true } });
  // Render each diagram on its own, so one bad diagram is reported by number and doesn't stop the rest
  window.addEventListener("load", async () => {
    const failures = [];
    const nodes = [...document.querySelectorAll(".mermaid")];
    for (const [i, node] of nodes.entries()) {
      try {
        const { svg } = await mermaid.render("diagram-" + (i + 1), node.textContent);
        node.innerHTML = svg;
      } catch (e) {
        failures.push("diagram " + (i + 1) + ": " + String(e.message || e).split("\n").slice(0, 3).join(" "));
      }
    }
    if (failures.length) document.body.setAttribute("data-mermaid-error", failures.join(" | "));
    document.body.setAttribute("data-mermaid-done", "true");
  });
</script>
HTML

pandoc "$NAME.md" -f gfm -t html5 --standalone --embed-resources=false \
  --metadata pagetitle="Acceptance testing pattern" \
  --lua-filter mermaid.lua --css pdf.css -H "$OUT/mermaid.html" -o "$OUT/$NAME.html"
cp pdf.css "$OUT/"

# Fail the build if any diagram doesn't render
"$CHROME" --headless=new --disable-gpu --virtual-time-budget=30000 --dump-dom "file://$OUT/$NAME.html" \
  2>/dev/null > "$OUT/rendered.html"
grep -q '<body[^>]*data-mermaid-done="true"' "$OUT/rendered.html" || { echo "Mermaid didn't finish rendering" >&2; exit 1; }
if grep -q '<body[^>]*data-mermaid-error=' "$OUT/rendered.html"; then
  echo "A Mermaid diagram failed to render:" >&2
  grep -oE '<body[^>]*data-mermaid-error="[^"]*"' "$OUT/rendered.html" | sed 's/.*data-mermaid-error=//' >&2 || true
  exit 1
fi
echo "Rendered $(grep -o '<svg' "$OUT/rendered.html" | wc -l | tr -d ' ') diagrams"

"$CHROME" --headless=new --disable-gpu --virtual-time-budget=30000 --no-pdf-header-footer \
  --print-to-pdf="$PWD/$NAME.pdf" "file://$OUT/$NAME.html" 2>/dev/null
echo "Wrote $PWD/$NAME.pdf"
