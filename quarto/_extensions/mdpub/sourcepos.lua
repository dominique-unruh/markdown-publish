-- Tag every top-level "anchorable" block in document order so the preview
-- overlay can resolve a click back to a source position. The id is just an
-- index; the overlay translates index → {file, line} via window.mdpubLineMap
-- (populated by the lines-codegen pre-render script).
--
-- We tag *only* document.blocks (top-level) so the index count matches the
-- pre-render scanner. Click handling in the overlay walks up to the nearest
-- ancestor with the id, so clicks deeper in the AST still resolve to the
-- enclosing top-level block.

local function tag(el, idx)
  local id = "mdpub-line-" .. idx
  if el.attr ~= nil then
    if el.attr.identifier == nil or el.attr.identifier == "" then
      el.attr.identifier = id
    else
      -- preserve an existing id (e.g. Quarto's auto-generated heading id)
      -- and surface ours as a data attribute instead
      el.attr.attributes["mdpub-line"] = tostring(idx)
    end
    return el
  end
  -- AST nodes without `.attr` (Para, BulletList, OrderedList, BlockQuote, …)
  -- can't carry an id directly, so we wrap them in a Div. The Div has no
  -- default styling so the rendered layout is unchanged.
  return pandoc.Div({ el }, pandoc.Attr(id, {}, {}))
end

local anchorable = {
  Header = true, Para = true, Plain = true,
  BulletList = true, OrderedList = true, DefinitionList = true,
  BlockQuote = true, LineBlock = true,
  CodeBlock = true, Table = true, Figure = true, Div = true,
}

function Pandoc(doc)
  local idx = 0
  doc.blocks = doc.blocks:map(function(b)
    if anchorable[b.t] then
      local out = tag(b, idx)
      idx = idx + 1
      return out
    end
    return b
  end)
  return doc
end
