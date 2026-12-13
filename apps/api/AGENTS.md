# API instructions

Use jOOQ for application persistence. Prefer generated tables, fields, and typed expressions and projections. Preserve PostgreSQL semantics, locking, Spring transaction boundaries, and database constraints.

## Schema changes

Follow this order whenever the database schema changes:

1. Write or modify the Flyway migration.
2. Run `./gradlew generateJooq` from `apps/api` to regenerate the tracked Java types from disposable PostgreSQL initialized by Flyway.
3. Confirm the Java language server indexes the generated source directory and resolves the types you need. Refresh the Gradle project model if needed.
4. Implement the dependent application code against the generated types.
5. Inspect the Java language server diagnostics for the affected sources and resolve errors.
6. Run the relevant PostgreSQL integration tests.

Never manually edit generated sources or write application code against hypothetical generated types. If generation or language-server diagnostics are unavailable, report the blocked step explicitly.
