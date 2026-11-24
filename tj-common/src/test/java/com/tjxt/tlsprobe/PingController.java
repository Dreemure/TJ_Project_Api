package com.tjxt.tlsprobe;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 探测端点：只用来断言「这个端口到底说 HTTP 还是 HTTPS」。 */
@RestController
public class PingController {

    @GetMapping("/ping")
    public String ping() {
        return "pong";
    }
}
