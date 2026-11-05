package com.tjxt.messageservice.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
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
 * 系统通告的任务表，可以延期或定期发送通告
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("notice_task")
public class NoticeTask implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 公告任务id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 任务对应的通知模板id
     */
    @TableField
    private Long templateId;

    /**
     * 任务级跳转目标，可为空。
     * <p>使用 ALWAYS 更新策略，允许把目标真正清空为 NULL。
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long bizId;

    /**
     * 跳转目标的业务类型，如 COURSE/QA/NOTE，可为空
     * <p>必须与 {@link #bizId} 成对使用：只给 id 不给类型，前端无法决定跳向哪一页。</p>
     *
     * <p>★ {@code updateStrategy = ALWAYS} 的理由同 {@link #bizId}：要能真正清空。</p>
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String bizType;

    /**
     * 任务名称
     */
    @TableField
    private String name;

    /**
     * true-通知所有人;false-通知部分人。默认false
     */
    @TableField
    private Boolean partial;

    /**
     * 任务预期执行时间
     */
    @TableField
    private LocalDateTime pushTime;

    /**
     * 任务重复执行次数上限，0则不重复
     */
    @TableField
    private Integer maxTimes;

    /**
     * 任务延迟执行时间间隔，单位是分钟
     */
    @TableField
    private Integer interval;

    /**
     * 任务失效时间
     */
    @TableField
    private LocalDateTime expireTime;

    /**
     * 任务是否已经完成
     */
    @TableField
    private Boolean finished;

    /**
     * 创建人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：MP 3.5.x 只在字段上有
     * {@code @TableField(fill = ...)} 时才会调用 {@code MyBatisAutoFillHandler}
     * （{@code TableInfo.isWithInsertFill()} 就是由它推导的）；而本表的
     * {@code creater} 是 {@code bigint NOT NULL} 且无默认值，
     * 漏了注解插入会直接报 {@code 1364 Field 'creater' doesn't have a default value}。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有注解填充器不会执行
     * （原因同上），而 {@code updater} 同样是 {@code bigint NOT NULL} 无默认值。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    /**
     * 创建时间
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    @TableField
    private LocalDateTime updateTime;
}
