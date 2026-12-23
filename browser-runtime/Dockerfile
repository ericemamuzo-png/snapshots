FROM node:22-bookworm-slim

ENV NODE_ENV=production
ENV PORT=8788
ENV SESSION_ROOT=/tmp/snapshots-sessions

RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg xvfb x11-utils fonts-liberation fonts-noto-color-emoji \
    ca-certificates dumb-init && \
    rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev && npx playwright install --with-deps chromium
COPY server.js ./

RUN mkdir -p /tmp/snapshots-sessions && chown -R node:node /app /tmp/snapshots-sessions
USER node

EXPOSE 8788
ENTRYPOINT ["dumb-init", "--"]
CMD ["node", "server.js"]
