package com.tjxt.tjcommon.Utils;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import jakarta.validation.ConstraintViolation;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * 手动执行Violation处理校验结果
 **/
public class ViolationUtils {

    /**
     * 处理处理。
     *
     * @param violations Bean Validation 返回的约束违规集合
     * @param <T> 参与转换或查询的数据类型
     */
    public static <T> void process(Set<ConstraintViolation<T>> violations) {
        if(CollUtils.isEmpty(violations)){
            return;
        }
        String message = violations.stream().map(ConstraintViolation::getMessage).collect(Collectors.joining("|"));
        throw new BadRequestException(message);
    }
}
