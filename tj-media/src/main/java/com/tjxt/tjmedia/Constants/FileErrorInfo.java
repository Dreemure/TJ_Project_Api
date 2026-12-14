package com.tjxt.tjmedia.Constants;

/**
 * 集中定义文件相关的业务错误。
 */
public interface FileErrorInfo {

    String MEDIA_NOT_EXISTS = "媒资不存在";
    String MEDIA_NOT_FREE = "课程不支持试看";
    String USER_NOT_EXISTS = "用户信息不存在";
    String MEDIA_QUOTE_NOT_EXISTS = "媒资引用信息查询异常";
    String MEDIA_IN_USE = "该视频已被课程引用，不能删除";
    String FILE_DELETE_FORBIDDEN = "无权删除该文件";
}

