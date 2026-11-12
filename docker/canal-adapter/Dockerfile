FROM eclipse-temurin:8-jre

WORKDIR /opt/canal/canal-adapter

COPY release/ ./
COPY entrypoint.sh /usr/local/bin/canal-adapter-entrypoint

RUN mkdir -p logs \
    && chmod +x bin/*.sh /usr/local/bin/canal-adapter-entrypoint

EXPOSE 8080

ENTRYPOINT ["/usr/local/bin/canal-adapter-entrypoint"]
