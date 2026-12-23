FROM node:24-alpine AS builder
WORKDIR /app
RUN apk add --no-cache libc6-compat && corepack enable

COPY package.json yarn.lock .yarnrc.yml ./
RUN yarn install --immutable
COPY . .
# Inlined into the client bundle at build time. The API origin, unset, means the API shares the web's origin; an unset
# sign-in client ID hides that provider's button.
ARG NEXT_PUBLIC_API_URL=""
ARG NEXT_PUBLIC_GOOGLE_CLIENT_ID=""
ARG NEXT_PUBLIC_APPLE_CLIENT_ID=""
# The iOS app's ID (Team ID, a dot, bundle ID); unset, the site claims no app.
ARG APPLE_APP_ID=""
ENV NEXT_PUBLIC_API_URL=$NEXT_PUBLIC_API_URL \
    NEXT_PUBLIC_GOOGLE_CLIENT_ID=$NEXT_PUBLIC_GOOGLE_CLIENT_ID \
    NEXT_PUBLIC_APPLE_CLIENT_ID=$NEXT_PUBLIC_APPLE_CLIENT_ID \
    APPLE_APP_ID=$APPLE_APP_ID \
    NEXT_TELEMETRY_DISABLED=1
RUN yarn build



FROM node:24-alpine AS runner
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    HOSTNAME=0.0.0.0 \
    PORT=3000

COPY --from=builder --chown=node:node /app/.next/standalone ./
COPY --from=builder --chown=node:node /app/.next/static ./.next/static
COPY --from=builder --chown=node:node /app/public ./public

USER node
EXPOSE 3000
CMD ["node", "server.js"]
