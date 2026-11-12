package com.tjxt.tjaigc.Model.Vo;

/**
 * 仅返回功能开关，不返回模型凭据。
 */
public record AiCapabilitiesVO(boolean chatEnabled, boolean audioEnabled) {}
