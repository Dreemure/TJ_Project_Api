package com.tjxt.tjcourse.Service;

import com.tjxt.tjcommon.Cqrs.CommandService;

/** 课程写模型入口。 */
public interface CourseCommandService extends CommandService {

    /**
     * 按客户端版本删除课程草稿并发布删除事件。
     *
     * @param id 课程 id
     * @param version 客户端读取的课程版本
     */
    void delete(Long id, Integer version);
}
