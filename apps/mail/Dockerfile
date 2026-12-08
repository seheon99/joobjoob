# Applies plan.ndjson to Stalwart once and exits. Domains use upsert (never deleted);
# webhooks use reconcile, so the server holds exactly the ones in the plan.
FROM stalwartlabs/cli:1.0.14
COPY plan.ndjson /plan.ndjson
CMD ["apply", "--file", "/plan.ndjson"]
