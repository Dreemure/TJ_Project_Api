package com.tjxt.tjcommon.Autoconfigure.Mybatis;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.tjxt.tjcommon.Utils.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

import static com.tjxt.tjcommon.Constants.Constant.DATA_FIELD_NAME_CREATER;
import static com.tjxt.tjcommon.Constants.Constant.DATA_FIELD_NAME_UPDATER;

/**
 * 按当前用户填充创建人、更新人和时间字段，不覆盖已有值。
 * <p>需要自动填充的字段必须声明 @TableField(fill = ...)，包括时间字段。
 * <p>未传递用户上下文时无法填充操作人；数据库无默认值时可能拒绝 INSERT。
 * <p>机制和排查见 docs/architecture/overview.md。
 */
@Slf4j
@Component
public class MyBatisAutoFillHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        // 1. 获取当前用户 ID（可能为 null，表示未登录）
        Long userId = UserContext.getUser();
        // 2. 自动填充创建人（如果实体类有该字段且未设置）
        if (metaObject.hasSetter(DATA_FIELD_NAME_CREATER)) {
            Object createVal = getFieldValByName(DATA_FIELD_NAME_CREATER, metaObject);
            if (createVal == null && userId != null) setFieldValByName(DATA_FIELD_NAME_CREATER, userId, metaObject);
        }
        // 3. 自动填充更新时间（可选）
        if (metaObject.hasSetter("createTime")) setFieldValByName("createTime", LocalDateTime.now(), metaObject);
        // 4. 更新人字段在插入时也可以同步填充（视业务需要）
        updateFill(metaObject);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        Long userId = UserContext.getUser();
        if (metaObject.hasSetter(DATA_FIELD_NAME_UPDATER) && userId != null) {
            Object updateVal = getFieldValByName(DATA_FIELD_NAME_UPDATER, metaObject);
            if (updateVal == null) setFieldValByName(DATA_FIELD_NAME_UPDATER, userId, metaObject);
        }
        // 填充更新时间
        if (metaObject.hasSetter("updateTime")) {
            setFieldValByName("updateTime", LocalDateTime.now(), metaObject);
        }
    }
}
