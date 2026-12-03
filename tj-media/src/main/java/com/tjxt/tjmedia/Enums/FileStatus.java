package com.tjxt.tjmedia.Enums;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import lombok.Getter;

import static com.tjxt.tjmedia.Enums.FileErrorInfo.Msg.INVALID_FILE_STATUS;

/**
 * 定义文件状态在业务中的可选值。
 */
@Getter
public enum FileStatus {
    UPLOADING(1, "上传中"),
    UPLOADED(2, "已上传"),
    PROCESSED(3, "已处理"),
    ;
    @EnumValue
    private final int value;
    private final String desc;

    FileStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 解析文件状态。
     *
     * @param value 传入的值
     * @return 文件状态
     */
    public static FileStatus of(int value) {
        return switch (value) {
            case 1 -> UPLOADING;
            case 2 -> UPLOADED;
            case 3 -> PROCESSED;
            default -> throw new BadRequestException(INVALID_FILE_STATUS);
        };
    }
}

