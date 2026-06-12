-- Placeholder shortcode `{{< symbol-index >}}`. Emits a Pandoc Div with a marker
-- class; `resolve-symbol-index.lua` (a Pandoc filter that runs after shortcodes)
-- replaces it with the actual table.
function symbol_index(_args, _kwargs, _meta)
  return pandoc.Div(
    { pandoc.Para({}) },
    pandoc.Attr("", { "mdpub-symbol-index-placeholder" }, {})
  )
end

return { ["symbol-index"] = symbol_index }
