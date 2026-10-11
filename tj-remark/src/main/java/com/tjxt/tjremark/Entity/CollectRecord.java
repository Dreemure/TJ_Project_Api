package com.tjxt.tjremark.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 收藏记录表
 * </p>
 *
 * <p><b>为什么和 {@link LikedRecord} 长成一个样子</b>：点赞与收藏在领域上都是
 * 「用户对某个业务对象的标记关系」—— 都是 {@code user_id + biz_id + biz_type}
 * 三元组，都只需要"有没有"这一个事实（不需要数量、不需要状态机）。
 * 因此这里**沿用同一套结构**，而不是另起一套（比如做成"收藏夹"表）。
 * 好处是：前端的收藏/取消收藏与点赞/取消点赞可以共用一套请求与回显逻辑，
 * 后端两个 Service 的写法也完全对称。</p>
 *
 * <p><b>表结构依据</b>：{@code db/schema.sql} 的 {@code tj_remark.collect_record}：
 * {@code id / user_id / biz_id / biz_type(默认 'COURSE') / create_time / update_time}，
 * 唯一键 {@code uk_user_biz(user_id, biz_id, biz_type)}。
 * 列名与属性名交给 MyBatis-Plus 的驼峰映射处理，不额外写 {@code @TableField("user_id")}。</p>
 *
 * <p><b>与 liked_record 的一处关键差异</b>：collect_record 上**有唯一键**
 * （liked_record 没有）。所以这里的"重复收藏"可以被数据库兜住，
 * 实现里"先查后插 + 捕获唯一键冲突"是真正幂等的（详见
 * {@code CollectRecordServiceImpl#collect}）。</p>
 *
 * @author 虎哥
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("collect_record")
public class CollectRecord implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键id
     *
     * <p><b>为什么是 {@link IdType#AUTO}</b>：schema 里这一列是
     * {@code bigint NOT NULL AUTO_INCREMENT}，自增值由数据库给。
     * 与 {@link LikedRecord} 的选择理由一致（两张表的建表语句就是同一个模板）。</p>
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 用户id（收藏人）
     */
    @TableField
    private Long userId;

    /**
     * 收藏的业务id（bizType=COURSE 时是课程id）
     */
    @TableField
    private Long bizId;

    /**
     * 收藏的业务类型（schema 默认 'COURSE'，见 {@code CollectRecordServiceImpl#DEFAULT_BIZ_TYPE}）
     */
    @TableField
    private String bizType;

    /**
     * 创建时间（收藏时间）
     *
     * <p>不写 {@code @TableField(fill = FieldFill.INSERT)}：tj-common 的
     * {@code MyBatisAutoFillHandler} 是按**字段名**填充的（{@code metaObject.hasSetter("createTime")}），
     * 不依赖 {@code FieldFill} 注解；加上注解反而会与数据库默认值
     * （{@code DEFAULT CURRENT_TIMESTAMP}）重复。与 {@link LikedRecord} 保持一致。</p>
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间（同上，由 MyBatisAutoFillHandler 或数据库默认值填充）
     */
    @TableField
    private LocalDateTime updateTime;
}
