# Offline derivative: BASE_IMAGE must be the inspected immutable deployed image.
ARG BASE_IMAGE
FROM ${BASE_IMAGE}
COPY server/app /app/app
COPY server/scripts /app/scripts
COPY server/.env.example /app/.env.example
COPY wheels/tzdata-2026.6-py2.py3-none-any.whl /tmp/aura-weekly-tzdata.whl
RUN mv /tmp/aura-weekly-tzdata.whl /tmp/tzdata-2026.6-py2.py3-none-any.whl && \
    pip install --no-index --no-deps /tmp/tzdata-2026.6-py2.py3-none-any.whl && \
    rm /tmp/tzdata-2026.6-py2.py3-none-any.whl
# Inherit the production runtime; Compose preserves its single-worker command.
