package com.tjxt.tjxeam.Entity;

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
 * 考试记录，课程名等展示字段保存作答时的快照。
 * <p>active_flag 为支撑未交卷唯一约束的生成列，不映射到实体，避免写入失败。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("exam_record")
public class ExamRecord implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 考试记录id（DB 自增）
     * <p>取题接口返回的 {@code examId} 就是这个 id，交卷时前端原样回传。</p>
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 学员id
     * <p>只从 {@code UserContext} 取，接口不接收前端传入，否则等于允许替别人考试。</p>
     */
    @TableField
    private Long userId;

    /**
     * 课程id
     */
    @TableField
    private Long courseId;

    /**
     * 课程名称（冗余）
     */
    @TableField
    private String courseName;

    /**
     * 小节id，练习按小节组织
     * <p>DB 侧是 {@code NOT NULL}：它既是取题的唯一入口（缺它 {@code getExam} 直接 400），
     * 也参与唯一索引 {@code uk_active_record} 的判重 —— 允许 NULL 会让判重在那些行上失效。</p>
     */
    @TableField
    private Long sectionId;

    /**
     * 小节名称（冗余）
     */
    @TableField
    private String sectionName;

    /**
     * 考试/测试名称
     * <p>schema 里没有独立的试卷表，一次练习/考试就是一个小节，所以取题时直接落小节名。</p>
     */
    @TableField
    private String examName;

    /**
     * 类型：1练习，2考试
     */
    @TableField
    private Integer examType;

    /**
     * 得分（交卷时回填，未交卷为0）
     */
    @TableField
    private Integer score;

    /**
     * 总分（交卷时回填，未交卷为0）
     */
    @TableField
    private Integer totalScore;

    /**
     * 是否通过：0否，1是；null=含主观题待人工批阅，结果未定
     * <p>用包装类型 Boolean 而不是 tinyint：tinyint 与 Boolean 之间由 MyBatis 的
     * BooleanTypeHandler 用 getBoolean/setBoolean 转换，不受 JDBC 驱动 tinyInt1isBit 的影响。</p>
     */
    @TableField
    private Boolean passed;

    /**
     * 批阅状态：0作答中，1已出分（无需人工批阅），2待批阅，3已批阅
     */
    @TableField
    private Integer status;

    /**
     * 批阅人id（只有经过人工批阅的记录才有）
     */
    @TableField
    private Long reviewerId;

    /**
     * 批阅完成时间
     */
    @TableField
    private LocalDateTime reviewTime;

    /**
     * 作答时长（秒）：记录创建（首次进入练习）到交卷
     */
    @TableField
    private Integer duration;

    /**
     * 交卷时间，为空表示还没交卷
     * <p>「我的考试」列表与成绩都以它为准：为空即「作答中」，不展示也不参与统计。</p>
     */
    @TableField
    private LocalDateTime commitTime;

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
