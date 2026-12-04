# ADR 0001 — Registrar decisões de arquitetura em ADRs

- **Status:** Aceito
- **Data:** 2026-12-04

## Contexto

As decisões técnicas do projeto estavam espalhadas pelo README, pelo CLAUDE.md e por mensagens de commit. Quem chega
ao repositório vê o que foi feito, mas não por que, nem quais alternativas foram descartadas.

## Decisão

Cada decisão de arquitetura relevante ganha um ADR curto em `docs/adr/`, numerado em sequência, com contexto,
decisão e consequências. O README resume as decisões e aponta para os ADRs.

## Consequências

- O histórico das decisões fica versionado junto com o código e entra na revisão dos PRs.
- Uma mudança de rumo vira um ADR novo, que substitui o anterior, em vez de reescrever o passado.
- Há um custo pequeno de manutenção: uma decisão nova precisa do seu ADR no mesmo PR.
