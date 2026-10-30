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
 * <p>
 * 考试/练习记录：一次作答 = 一条记录
 * </p>
 *
 * <p><b>为什么课程名/小节名/试卷名要冗余在这里</b>：表注释（db/schema.sql）写明了是
 * 「避免列表页回查课程」。「我的考试」是个人中心的高频页，如果每翻一页都去调课程服务
 * gRPC，列表延迟就绑死在课程服务上；代价是课程改名后历史记录里仍是旧名 —— 而成绩单要的
 * 恰恰是「当时」的名字，所以这个冗余是业务上正确的，不只是性能妥协。</p>
 *
 * <p><b>表里的 {@code active_flag} 刻意不映射到本实体</b>：它是 MySQL 生成列
 * （{@code IF(commit_time IS NULL, 0, NULL)}），存在的唯一目的是支撑唯一索引
 * {@code uk_active_record}（同一用户同一小节同一类型最多一条未交卷记录：
 * 未交卷时为 0，已交卷时为 NULL，而 NULL 在唯一索引里互不相等，所以历史记录不限条数）。
 * 映射进来只会让 MyBatis-Plus 把它拼进 INSERT/UPDATE 的列清单，而生成列不允许被写入，
 * 每次插入都会报 "The value specified for generated column ... is not allowed"。
 * 所以这里没有该字段：读的时候它不参与映射（MyBatis 会忽略未映射的列），写的时候也不在列清单里。</p>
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
     * 是否通过：0否，1是（交卷时回填）
     * <p>用包装类型 Boolean 而不是 tinyint：tinyint 与 Boolean 之间由 MyBatis 的
     * BooleanTypeHandler 用 getBoolean/setBoolean 转换，不受 JDBC 驱动 tinyInt1isBit 的影响。</p>
     */
    @TableField
    private Boolean passed;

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
