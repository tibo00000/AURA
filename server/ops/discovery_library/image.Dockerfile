ARG BASE_IMAGE=aura-api:isrc-local-0.10.0-20261204
FROM ${BASE_IMAGE}
COPY server/app /app/app
COPY server/scripts /app/scripts
COPY server/.env.example /app/.env.example
# Preserve the verified production dependencies and single-worker command.
