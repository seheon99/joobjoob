---
status: accepted
---

# Newsletters come only from an operator-curated catalog

Users can only subscribe to newsletters in the catalog. Each catalog newsletter is one hand-written Spring bean that implements a single interface (`NewsletterSource`). The bean covers everything for that newsletter: sender matching, signing up, confirming double opt-in, recognising mail that isn't a letter, and splitting a letter into articles with ads labelled "광고". joobjoob signs up and confirms by itself, except when a captcha forces a manual signup.

We chose this because every newsletter lays out its content and signup differently, and a hand-written parser per sender is the only way to get one article per piece reliably for the MVP. The catalog lives in code, not in the database, so adding a newsletter means adding a class and redeploying. Mail from newsletters outside the catalog never becomes articles until the operator adds them.

## Considered Options

- **A generic or LLM-generated parser for any newsletter (#48):** rejected for the MVP because its output can't be trusted without review, and wrong splits would corrupt the metric.
- **The user subscribes by hand to any newsletter:** rejected because confirmation mail and unsupported layouts would reach users as broken articles.
- **A separate parser service behind a message queue:** rejected as extra infrastructure. Parsing runs inside the API, and Stalwart keeps the raw mail, so nothing is lost.

## Consequences

- The catalog grows only as fast as the operator writes beans. Newsletter requests show which ones to write next.
- Signing up automatically from a single server IP may hit rate limits or break a newsletter's terms. We accept that risk for the MVP.
