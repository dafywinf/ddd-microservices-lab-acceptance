-- Turns ```mermaid code blocks into <div class="mermaid"> for mermaid.js to render in the browser
function CodeBlock(block)
  if block.classes[1] == "mermaid" then
    local text = block.text:gsub("&", "&amp;"):gsub("<", "&lt;"):gsub(">", "&gt;")
    return pandoc.RawBlock("html", '<div class="mermaid">\n' .. text .. '\n</div>')
  end
end
