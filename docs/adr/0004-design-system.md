---
status: accepted
---

# The web client takes its design system from the design artifact, restyling the Catalyst kit in place

> **Tracked in #93.** Hold is removed separately, in #99.

The design system is specified in a claude.ai Design System artifact: https://claude.ai/artifact/SSugUshRh4jXqFCayE8Df3 (titled after the project). Until someone runs `/design-sync` by hand, the artifact is the spec and is edited by hand; the code follows it. After a sync, the code is the source of truth and the artifact is rebuilt from it.

`apps/web` gets there by restyling its Catalyst kit (`src/components/base/`) in place rather than replacing it:

- **The kit keeps its files, its props and its Headless UI wiring** (`data-hover`, `data-focus`, `data-disabled`, `DataInteractive`). Only the style tables are rewritten onto the design tokens. Props change only where the design needs it: Button's variants become primary, secondary, outline and ghost. Kit files nothing imports are deleted, not restyled.
- **Components the kit lacks** (Top, Tab, ListHeader, ListRow, DecisionBar, SwipeCard) are added beside it in `src/components/base/`, built from the kit's own Button, Link and Text. Cover only illustrates the artifact and has no code. BottomCTA waits until a screen exists whose whole point is one action.
- **Token names come from the artifact's `tokens.json`**: the colors `canvas`, `surface`, `fill`, `hairline`, `ink`, `ink-secondary`, `ink-muted`, `primary`, `primary-soft`, `on-primary`, `negative`, `warning`, `positive`, `swipe-discard`, `swipe-pick`, `on-decision`, plus its space, radius, size and type scales, all in Tailwind's `@theme`. There are no aliases for older names, now or later: a renamed token is renamed at every call site.
- **Light and dark both ship, and dark follows the system.** Each color is one CSS variable, with light values at `:root` and dark values under `@media (prefers-color-scheme: dark)`. Components use only semantic utilities (`bg-surface`, `text-ink`), so there is no `.dark` variant and no `dark:` class anywhere.
- **Two typefaces, each with one job.** Spoqa Han Sans Neo (400, 500, 700; the official KS X 1001 subset) is the default for all interface text, the legal pages included. Maru Buri (400, 700) is only for the article's title and summary on the card.

Domain names win over the artifact's: code says Article, Pick and Discard (UI 소식, 챙기기, 버리기). The artifact's "story", "store" and "skip" are aliases in its prose, never in props or types.

## Considered Options

- **Replace the kit with new components and delete it:** rejected. Button, Link and Text alone are imported 37 times, the kit's Headless UI state wiring is what the design's interaction rules ask for, and two Buttons side by side would split the look while the move was under way.
- **Keep `dark:` classes with a class-based dark variant:** rejected. Every component would carry two palettes, and a missed `dark:` class shows up only in one mode. One set of variables switched by the system setting can't drift.
- **Keep the old token names as aliases during the move:** rejected. Aliases outlive the move, and two names for one color let new code pick the wrong one.

## Consequences

- Catalyst updates can no longer be copied over a kit file: the style tables are ours. A component brought back from Catalyst is restyled onto the tokens before it is used.
- There is no in-app light/dark toggle. Adding one later means a class or attribute on `:root` overriding the media query, without touching components.
- Article text on the card depends on Maru Buri and everything else on Spoqa: both are self-hosted under `public/fonts/` with their OFL texts.
