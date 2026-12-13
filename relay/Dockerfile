FROM node:24-alpine
WORKDIR /app
COPY --chown=node:node server.ts ./server.ts
USER node
EXPOSE 8787
CMD ["node", "server.ts"]
