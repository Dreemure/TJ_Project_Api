package com.tjxt.tjaigc;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
        properties = {
            "spring.config.name=aigc-smoke", "spring.application.name=aigc-service",
            "spring.cloud.nacos.discovery.enabled=false", "spring.cloud.nacos.config.enabled=false",
            "spring.grpc.server.port=0", "spring.cloud.sentinel.enabled=false", "spring.flyway.enabled=false"
        })
class ApplicationSmokeTest {
    @Test
    void startsWithEmbeddedDatabaseAndWithoutModelCredentials() {}
}
