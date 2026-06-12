-- Pandoc filter run by Quarto after shortcodes. Two passes:
--
-- Pass 1: walk every Math node + every `::: {.formula} … :::` div, extract
--         backslash-prefixed symbols, classify each as `macro` (declared in
--         math-macros.yaml, loaded via doc.meta.macros) or `symbol`.
--         The formula divs are also rewritten to DisplayMath.
--
-- Pass 2: replace `:::.mdpub-symbol-index-placeholder` divs with a real Table.
--
-- Two passes are needed because the placeholder can appear before all Math
-- nodes in document order (e.g. a Table of Contents at the top of the doc).

local blacklist = {
  frac = true, sqrt = true, sum = true, int = true, prod = true, lim = true,
  log = true, ln = true, exp = true, sin = true, cos = true, tan = true,
  ["left"] = true, ["right"] = true, ["begin"] = true, ["end"] = true,
  label = true, ["ref"] = true, cite = true, text = true, mathbb = true,
  mathcal = true, mathrm = true, mathit = true, mathbf = true, mathsf = true,
  mathtt = true, operatorname = true, newcommand = true,
  alpha = true, beta = true, gamma = true, delta = true, epsilon = true,
  varepsilon = true, zeta = true, eta = true, theta = true, iota = true,
  kappa = true, lambda = true, mu = true, nu = true, xi = true, pi = true,
  rho = true, sigma = true, tau = true, upsilon = true, phi = true,
  varphi = true, chi = true, psi = true, omega = true,
  Gamma = true, Delta = true, Theta = true, Lambda = true, Xi = true,
  Pi = true, Sigma = true, Upsilon = true, Phi = true, Psi = true, Omega = true,
  infty = true, partial = true, nabla = true, leq = true, geq = true,
  neq = true, approx = true, ["equiv"] = true, cdot = true, times = true,
  ["in"] = true, notin = true, subset = true, subseteq = true, cup = true,
  cap = true, ["to"] = true, rightarrow = true, leftarrow = true,
  Rightarrow = true, Leftarrow = true, forall = true, exists = true,
  emptyset = true,
}

local symbols = {}        -- order-preserving: index 1..N
local seen    = {}        -- name -> true
local macros  = {}        -- name -> true (declared in math-macros.yaml)

local function record(name)
  if seen[name] then return end
  seen[name] = true
  symbols[#symbols + 1] = { name = name, kind = macros[name] and "macro" or "symbol" }
end

local function scan_math(latex)
  for name in latex:gmatch("\\([a-zA-Z]+)") do
    if not blacklist[name] then record(name) end
  end
end

local function collect_macros(meta)
  local m = meta and meta.macros
  if not m then return end
  for _, entry in ipairs(m) do
    local n = entry.name
    if n then macros[pandoc.utils.stringify(n)] = true end
  end
end

-- ----- pass 1: collect + rewrite ::: .formula divs --------------------------

-- Reconstruct latex source from an AST node. Walks inlines and copies raw text;
-- `pandoc.utils.stringify` discards backslash sequences which Pandoc parsed as
-- RawInline LaTeX, so we re-extract them by hand.
local function latex_of_inlines(inlines)
  local out = {}
  for _, inl in ipairs(inlines) do
    if inl.t == "Str" then
      out[#out + 1] = inl.text
    elseif inl.t == "Space" then
      out[#out + 1] = " "
    elseif inl.t == "SoftBreak" or inl.t == "LineBreak" then
      out[#out + 1] = "\n"
    elseif inl.t == "Math" then
      -- nested math inside the div: keep the raw latex
      out[#out + 1] = inl.text
    elseif inl.t == "RawInline" then
      out[#out + 1] = inl.text
    elseif inl.t == "Code" then
      out[#out + 1] = inl.text
    elseif inl.content then
      out[#out + 1] = latex_of_inlines(inl.content)
    end
  end
  return table.concat(out)
end

local function latex_of_blocks(blocks)
  local parts = {}
  for _, blk in ipairs(blocks) do
    if blk.t == "Para" or blk.t == "Plain" then
      parts[#parts + 1] = latex_of_inlines(blk.content)
    elseif blk.t == "RawBlock" then
      parts[#parts + 1] = blk.text
    elseif blk.t == "CodeBlock" then
      parts[#parts + 1] = blk.text
    elseif blk.content then
      parts[#parts + 1] = latex_of_blocks(blk.content)
    end
  end
  return table.concat(parts, "\n")
end

local function div_to_math(el)
  if not el.classes:includes("formula") then return nil end
  local latex = latex_of_blocks(el.content)
  local label = el.attributes and el.attributes.label
  if label and label ~= "" then
    latex = latex .. "\\label{" .. label .. "}"
  end
  scan_math(latex)
  return pandoc.Para({ pandoc.Math("DisplayMath", latex) })
end

local pass1 = {
  traverse = "topdown",
  Meta = function(meta) collect_macros(meta); return nil end,
  Math = function(el)   scan_math(el.text);   return nil end,
  Div  = function(el)   return div_to_math(el) end,
}

-- ----- pass 2: replace symbol-index placeholders ---------------------------

local function build_table()
  if #symbols == 0 then
    return pandoc.Para({ pandoc.Emph({ pandoc.Str("(no symbols)") }) })
  end
  local rows = {}
  for _, s in ipairs(symbols) do
    -- Render the symbol as `\texttt{\name}` rather than as inline math, because
    -- 0-arg math of an n-arg macro (e.g. `\(\norm\)`) errors in LaTeX. Code maps
    -- to <code> in HTML and \texttt{…} in LaTeX, which is plenty for an index.
    local sym = pandoc.Code("\\" .. s.name)
    local lbl = s.kind == "macro"
      and pandoc.Str("macro \\" .. s.name)
      or  pandoc.Str("symbol")
    rows[#rows + 1] = { { pandoc.Plain({ sym }) }, { pandoc.Plain({ lbl }) } }
  end
  return pandoc.utils.from_simple_table(pandoc.SimpleTable(
    pandoc.Inlines({}),
    { pandoc.AlignLeft, pandoc.AlignLeft },
    { 0, 0 },
    { { pandoc.Plain({ pandoc.Str("Symbol") }) },
      { pandoc.Plain({ pandoc.Str("Description") }) } },
    rows
  ))
end

local pass2 = {
  Div = function(el)
    if el.classes:includes("mdpub-symbol-index-placeholder") then
      return build_table()
    end
    return nil
  end,
}

return { pass1, pass2 }
