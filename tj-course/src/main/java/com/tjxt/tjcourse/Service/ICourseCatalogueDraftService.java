package com.tjxt.tjcourse.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcourse.Entity.CourseCatalogueDraft;
import com.tjxt.tjcourse.Model.Dto.CataSaveDTO;
import com.tjxt.tjcourse.Model.Dto.CataSubjectDTO;
import com.tjxt.tjcourse.Model.Dto.CourseMediaDTO;
import com.tjxt.tjcourse.Model.Dto.CourseTopicsSaveDTO;
import com.tjxt.tjcourse.Model.Vo.CataSimpleSubjectVO;
import com.tjxt.tjcourse.Model.Vo.CataVO;

import java.util.List;
import java.util.Map;

/**
 * <p>
 * 目录草稿 服务类
 * </p>
 */
public interface ICourseCatalogueDraftService extends IService<CourseCatalogueDraft> {

    /**
     * 保存课程对应的目录结构
     *
     * @param courseId 课程id
     * @param cataSaveDTOS 课程目录信息
     * @param step 传入的步骤
     * @param version 调用方持有的版本号
     */
    void save(Long courseId, List<CataSaveDTO> cataSaveDTOS, Integer step, Integer version);

    /**
     * 查询课程的目录
     *
     * @param courseId 要查询目录的课程 ID
     * @param see 为 {@code true} 时优先读取已发布目录，没有发布记录时再读草稿。为 {@code false} 时直接读草稿
     * @param withPractice 是否附带目录中的练习题
     * @return 课程目录树，没有可返回的目录时返回空列表
     */
    List<CataVO> queryCourseCatalogues(Long courseId, Boolean see, Boolean withPractice);

    /**
     * 保存媒资信息
     * @param courseId 课程ID
     * @param courseMediaDTOS 传入的课程媒资dtos
     * @param version 调用方持有的版本号
     */
    void saveMediaInfo(Long courseId, List<CourseMediaDTO> courseMediaDTOS, Integer version);

    /**
     * 保存草稿课程目录中的练习题。
     *
     * @param courseId 课程ID
     * @param cataSubjectDTOS 传入的目录题目dtos
     * @param version 调用方持有的版本号
     */
    void saveSuject(Long courseId, List<CataSubjectDTO> cataSubjectDTOS, Integer version);

    /**
     * 在同一事务中保存目录和题目绑定。
     *
     * @param courseId 课程ID
     * @param topics 调用方传入的课程topicssave数据
     * @param version 调用方持有的版本号
     */
    void saveTopics(Long courseId, CourseTopicsSaveDTO topics, Integer version);

    /**
     * 根据课程id，获取题目，用于草稿编辑
     *
     * @param courseId 要读取练习题关联的课程 ID
     * @return 可用于草稿编辑的目录节点及其题目关系
     */
    List<CataSimpleSubjectVO> getSuject(Long courseId);

    /**
     * 校验课程对应的目录数据完整，包含  视频，题目，
     *
     * @param courseId 要检查视频和练习信息是否完整的课程 ID
     */
    void checkCataInfoImplated(Long courseId);

    /**
     * 复制试题到架上
     *
     * @param courseId 要上架练习题关联的课程 ID
     * @param isFirstShelf 上架入口传入的首次上架标记，当前复制流程统一处理
     */
    void copySubjectToShelf(Long courseId, Boolean isFirstShelf);

    /**
     * copy目录到架上
     *
     * @param courseId 要上架目录的课程 ID
     * @param isFirstShelf 上架入口传入的首次上架标记，当前目录复制流程统一处理
     */
    void copyToShelf(Long courseId, Boolean isFirstShelf);

    /**
     * 计算当前课程中每个章媒资时长
     *
     * @param courseId 要统计媒资时长的课程 ID
     * @return 章 ID 到小节媒资总时长的映射，时长以秒为单位
     */
    Map<Long, Integer> calculateMediaDuration(Long courseId);

    /**
     * 课程总节和练习数，不包含章
     *
     * @param courseId 要统计目录节点数量的课程 ID
     * @return 小节和练习节点的合计数量
     */
    Integer totalSectionNums(Long courseId);

    /**
     * 根据类型查询课程小节/章/测试id列表
     *
     * @param courseId 要查询目录节点的课程 ID
     * @param types 允许匹配的目录节点类型编码列表
     * @return 属于指定课程且类型匹配的目录节点 ID
     */
    List<Long> queryCataIdsOfCourse(Long courseId, List<Integer> types);

}

