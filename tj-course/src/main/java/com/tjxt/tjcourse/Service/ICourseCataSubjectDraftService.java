package com.tjxt.tjcourse.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcourse.Entity.CourseCataSubjectDraft;

/**
 * <p>
 * 课程-题目关系表草稿 服务类
 * </p>
 */
public interface ICourseCataSubjectDraftService extends IService<CourseCataSubjectDraft> {
    /**
     * 删除不在的课程小节目录
     * @param courseId 要清理已不存在的目录节点所关联题目的课程 ID
     */
    void deleteNotInCataIdList(Long courseId);
}

