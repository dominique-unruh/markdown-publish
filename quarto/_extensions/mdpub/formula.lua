-- Quarto shortcode `{{< formula LATEX >}}` — emits an inline Pandoc Math node.
-- The LATEX argument is passed as a positional shortcode argument; we strip
-- surrounding backticks the author may have used for readability.
--
-- A block form is also available via a fenced div:
--     ::: {.formula label="eq:foo"}
--     \int_0^1 f(x)\,dx
--     :::
-- which `resolve-symbol-index.lua` turns into a DisplayMath node.

local function strip_backticks(s)
  return (s:gsub("^`+", ""):gsub("`+$", ""))
end

local function join_args(args)
  local parts = {}
  for _, a in ipairs(args) do
    parts[#parts + 1] = pandoc.utils.stringify(a)
  end
  return table.concat(parts, " ")
end

function formula(args, _kwargs, _meta)
  local src = strip_backticks(join_args(args))
  return pandoc.Math("InlineMath", src)
end

return { ["formula"] = formula }
