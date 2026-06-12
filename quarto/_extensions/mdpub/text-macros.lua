-- `{{< m disclaimer >}}` — substitute named text-macro defined in `text-macros.yaml`
-- (loaded into the doc metadata via `metadata-files:` in `_quarto.yml`). The macro
-- value is parsed as markdown and spliced inline.

function m(args, _kwargs, meta)
  if #args == 0 then
    return pandoc.Inlines({ pandoc.Str("[m: missing name]") })
  end
  local name = pandoc.utils.stringify(args[1])
  local macros = meta and meta["text-macros"]
  if not macros or not macros[name] then
    return pandoc.Inlines({ pandoc.Str("[m: unknown ‘" .. name .. "’]") })
  end
  local raw = pandoc.utils.stringify(macros[name])
  local doc = pandoc.read(raw, "markdown")
  -- The macro might be a single paragraph or multi-block; return whichever fits.
  if #doc.blocks == 1 and (doc.blocks[1].t == "Para" or doc.blocks[1].t == "Plain") then
    return doc.blocks[1].content
  end
  return pandoc.Inlines({ pandoc.RawInline("html", "<span>" .. raw .. "</span>") })
end

return { ["m"] = m }
