# Demo Paper

## Introduction

We define an operator $T$ acting on vectors $\norm{v}$ in $\R$.

This paragraph references the expected value $\E{X^2}$ of a random variable.
Inline links work: see [this site](https://example.org). Inline `code` too.

$$
\sigma = \sqrt{\frac{1}{n} \sum_{i=1}^{n} (x_i - \mu)^2}
$$

$$
\int_0^1 f(x)\,dx
$$

## Conditional content

This sentence is always visible.

@:when { flag = full }

The full version expands on $\alpha + \beta = \gamma$.
It also pulls in extra material that the casual reader doesn't see.

@:@

@:unless { flag = draft }

A *casual* note included unless `draft` is set.

@:@

## Including external files

@:include { path = "sections/proof.md" }

## Lists and tables

- bullet one
- bullet two with $\norm{v}^2$ inside
- bullet three

| Symbol | Meaning |
| --- | --- |
| $\R$ | real numbers |
| $\N$ | naturals |

## Symbol index

@:symbolIndex
