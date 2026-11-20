package com.tjxt.tjcommon.Constants;

import java.time.LocalDate;
import java.time.ZoneId;

/** Redis 中按业务日统计的去重课程访客。 */
public final class PortalVisitorMetrics {
    public static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Shanghai");
    public static final String TRACKING_START_KEY = "course:visitors:tracking-start";
    public static final long RETENTION_SECONDS = 16L * 24 * 60 * 60;

    private PortalVisitorMetrics() {}

    public static String dayKey(LocalDate date) {
        return "course:visitors:day:" + date;
    }
}
