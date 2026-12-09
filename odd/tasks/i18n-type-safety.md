# i18n type safety and unplugin-vue-i18n

Branch: main | Delivery: single change | Tests: `npm run typecheck`, `npx vitest run tests/unit/i18n.spec.ts`

## Specs

- **S1.** Locale resources are TypeScript modules: `frontend/src/i18n/locales/en.ts` (master) and `es.ts`. `MessageSchema` is `typeof en`, and `es` is validated with `satisfies MessageSchema`.
- **S2.** Translation keys stay compile-checked: `MessageKey` is derived from `MessageSchema` and `t()` rejects unknown keys. `tests/unit/i18n.spec.ts` keeps the `@ts-expect-error` assertions that prove invalid keys are rejected.
- **S3.** Both locales must carry the same key set; the i18n test compares the flattened key lists.
- **S4.** `@intlify/unplugin-vue-i18n` is NOT enabled while S1 holds. The plugin precompiles resource files (`.json`, `.json5`, `.yaml`, `<i18n>` blocks), not imported TypeScript modules, so with TS locales it would be a no-op; forcing `runtimeOnly` without precompiled messages would break the app.
- **S5.** Re-evaluation condition: adopt the plugin only together with a type-preserving source change, i.e. JSON/YAML locales plus generated TypeScript types (codegen), or a return to the hand-written `MessageSchema` interface. It must not regress S2.

## Evidence

Experiment on 2026-12-09 (reverted):

- Converted both locales to JSON, kept `MessageSchema = typeof en.json`, typed `messages` as `Record<AppLocale, MessageSchema>`, added the Vite plugin.
- `vue-tsc`: `Type instantiation is excessively deep and possibly infinite` at `frontend/src/router/index.ts`.
- The `@ts-expect-error` directives in `tests/unit/i18n.spec.ts` became unused, proving `MessageKey` stopped rejecting invalid keys.
- Root cause: the recursive `StringLeaves<MessageSchema>` over an imported JSON type is too deep, and the derived key union degrades.

## Tasks

- T1 (S1-S3): keep the TS locales and the derived schema. Done.
- T2 (S4-S5): do not add the plugin; document the re-evaluation condition. Done.

## Log

- L1 (user): "Genial pues dejemoslo como estan escribe una spec ODD o algo para que quede reflejado esta consideracion de diseño"
- L2: JSON + plugin experiment produced excessive type instantiation and lost key checking; reverted with `git restore`.
