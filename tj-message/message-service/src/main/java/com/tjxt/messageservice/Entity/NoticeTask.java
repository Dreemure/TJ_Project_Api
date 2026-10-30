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
     * 通知点击后的跳转目标业务id（如课程id），可为空
     * <p>为什么放在「任务」上而不是「模板」上：同一条模板会被多个任务复用
     * （例如"新课上线"模板分别推给不同的课程），跳转目标只有任务这一层才知道。
     * 为空表示这条推送不可跳转，前端按「有值才跳」处理。</p>
     *
     * <p><b>★ 为什么是 {@code updateStrategy = ALWAYS}</b>：MP 默认的更新策略是
     * {@code NOT_NULL}，{@code updateById} 会把值为 null 的字段从 SET 子句里省掉。
     * 而"清空跳转目标"恰恰就是要把这一列写成 null —— 用默认策略时这个操作**永远不生效**
     * （管理端以为清掉了，库里还留着旧值，用户点通知仍会跳到旧目标）。
     * 这一列与 {@link #bizType} 都是"空 = 不跳转"的业务语义字段，必须能真正写回 null。</p>
     *
     * <p>影响面已核对：{@code updateById} 只在 {@code updateNoticeTask} 一处调用；
     * 定时推送链路（{@code handleTask}）用的是显式 {@code lambdaUpdate().set(...)}，
     * 只 set finished/pushTime，不会被这里影响。</p>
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
