FROM eclipse-temurin:8-jre AS adapter-release

ADD https://github.com/alibaba/canal/releases/download/canal-1.1.7/canal.adapter-1.1.7.tar.gz /tmp/canal-adapter.tar.gz
RUN mkdir -p /opt/canal/canal-adapter \
    && tar -xzf /tmp/canal-adapter.tar.gz -C /opt/canal/canal-adapter

FROM eclipse-temurin:8-jre

WORKDIR /opt/canal/canal-adapter

COPY --from=adapter-release /opt/canal/canal-adapter/ ./
COPY entrypoint.sh /usr/local/bin/canal-adapter-entrypoint

RUN mkdir -p logs \
    && chmod +x bin/*.sh /usr/local/bin/canal-adapter-entrypoint

EXPOSE 8080

ENTRYPOINT ["/usr/local/bin/canal-adapter-entrypoint"]
