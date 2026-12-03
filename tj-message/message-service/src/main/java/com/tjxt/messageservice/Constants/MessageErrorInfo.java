package com.tjxt.messageservice.Constants;

/**
 * 集中定义消息相关的业务错误。
 */
public interface MessageErrorInfo {

    String NOTICE_TEMPLATE_CANNOT_USE = "通知模板已停用";

    String NOTICE_TEMPLATE_NOT_EXISTS = "通知模板不存在";

    String NOTICE_NOT_MESSAGE_TEMPLATE = "通知模板不是短信模板";

    String PLATFORM_IS_EMPTY = "短信平台信息为空";

    String NO_SUITABLE_TEMPLATE = "找不到可用的消息模板";

    String INBOX_MESSAGE_NOT_EXISTS = "消息不存在";

    String INBOX_MESSAGE_NOT_BELONG_TO_YOU = "无权操作该消息";
}

