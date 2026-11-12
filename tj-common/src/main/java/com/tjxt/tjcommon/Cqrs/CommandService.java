package com.tjxt.tjcommon.Cqrs;

/**
 * 写模型服务标记。
 *
 * <p>CommandService 负责事务、业务规则和聚合一致性。查询组装放到 QueryService，
 * 避免写服务同时承担复杂读取。</p>
 */
public interface CommandService {
}
