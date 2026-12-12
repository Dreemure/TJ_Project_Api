package com.tjxt.tjauth.Service;

/**
 * 限流规则：一个 Redis 计数维度（IP / Cookie / 账号…），窗口内次数用尽即视为超限。
 *
 * @param dimension     维度名，用于审计与排查
 * @param key           Redis 计数键
 * @param limit         窗口内允许次数
 * @param windowSeconds 窗口秒数
 */
public record RateRule(String dimension, String key, int limit, long windowSeconds) {
}
