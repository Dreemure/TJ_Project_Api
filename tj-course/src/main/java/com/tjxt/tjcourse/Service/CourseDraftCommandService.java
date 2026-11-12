package com.tjxt.tjcourse.Service;

import com.tjxt.tjcommon.Cqrs.CommandService;
import com.tjxt.tjcourse.Model.Dto.CourseBaseInfoSaveDTO;
import com.tjxt.tjcourse.Model.Vo.CourseSaveVO;

/**
 * 草稿课程的写入入口。
 *
 * <p>实现类负责事务、版本校验、状态变更和草稿聚合的一致性。</p>
 */
public interface CourseDraftCommandService extends CommandService {

    /**
     * 保存课程基础信息。
     *
     * @param courseBaseInfoSaveDTO 课程基础信息
     * @return 保存后的课程标识和版本
     */
    CourseSaveVO save(CourseBaseInfoSaveDTO courseBaseInfoSaveDTO);

    /**
     * 校验并递增草稿版本，供子表写入共用事务。
     *
     * @param id 课程 id
     * @param version 客户端读取的草稿版本
     */
    void advanceVersion(Long id, Integer version);

    /**
     * 更新草稿编辑进度。
     *
     * @param id 课程 id
     * @param step 已完成的步骤
     */
    void updateStep(Long id, Integer step);

    /**
     * 上架课程。
     *
     * @param id 课程 id
     * @param version 客户端读取的草稿版本
     */
    void upShelf(Long id, Integer version);

    /**
     * 下架课程。
     *
     * @param id 课程 id
     * @param version 客户端读取的正式课程版本
     */
    void downShelf(Long id, Integer version);

    /**
     * 删除课程草稿。
     *
     * @param id 课程 id
     */
    void delete(Long id);
}
