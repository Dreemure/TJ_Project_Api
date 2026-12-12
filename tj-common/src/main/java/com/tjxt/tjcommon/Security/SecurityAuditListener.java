package com.tjxt.tjcommon.Security;

/**
 * 安全事件监听器，实现方自行保证不阻塞、不抛异常。
 */
@FunctionalInterface
public interface SecurityAuditListener {

    /**
     * 消费一条安全事件。
     *
     * @param event 安全事件
     */
    void onAuditEvent(SecurityAuditEvent event);
}
