# syntax=docker/dockerfile:1
# Belegwerk: one image with the server (Java), the dashboard and the official KoSIT configuration.

FROM node:26-alpine AS web
WORKDIR /web
RUN npm install -g --allow-scripts=pnpm pnpm@12.15.0
COPY web/package.json web/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY web/ ./
RUN pnpm lint && pnpm build

FROM eclipse-temurin:25-jdk AS server
RUN apt-get update && apt-get install -y --no-install-recommends unzip curl ca-certificates && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY scripts/fetch-kosit.sh scripts/
RUN scripts/fetch-kosit.sh /kosit && rm -rf /kosit/suite /kosit/*.zip
COPY server/.mvn server/.mvn
COPY server/mvnw server/pom.xml server/
RUN cd server && ./mvnw -q -B dependency:go-offline
COPY server/src server/src
RUN cd server && ./mvnw -q -B package -DskipTests

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 --home /data belegwerk && mkdir -p /data && chown belegwerk /data
COPY --from=server /src/server/target/belegwerk.jar /opt/belegwerk/belegwerk.jar
COPY --from=server /kosit/config /opt/belegwerk/kosit
COPY --from=web /web/dist /opt/belegwerk/web
COPY LICENSE /opt/belegwerk/LICENSE
ENV BELEGWERK_DATA_DIR=/data \
    BELEGWERK_KOSIT_DIR=/opt/belegwerk/kosit \
    BELEGWERK_WEB_DIR=/opt/belegwerk/web \
    BELEGWERK_PORT=8080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Djava.io.tmpdir=/tmp"
# Mustang's FOP config enables font auto-detection, which also walks the working directory;
# from "/" it recurses into /proc and never returns. An empty working directory keeps rendering fast.
# jars in /opt/belegwerk/ext are on the classpath: this is where the proprietary cloud module plugs in
RUN mkdir -p /opt/belegwerk/work /opt/belegwerk/ext
WORKDIR /opt/belegwerk/work
USER belegwerk
VOLUME /data
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /api/health HTTP/1.0\r\n\r\n" >&3 && head -1 <&3 | grep -q " 200 "'
ENTRYPOINT ["java", "-cp", "/opt/belegwerk/belegwerk.jar:/opt/belegwerk/ext/*", "dev.pixelcity.belegwerk.Main"]
CMD ["serve"]
