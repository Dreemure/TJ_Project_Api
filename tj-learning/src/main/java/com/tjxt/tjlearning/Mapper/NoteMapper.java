package com.tjxt.tjlearning.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjlearning.Entity.Note;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Set;

/**
 * <p>
 *  Mapper 接口
 * </p>
 */
public interface NoteMapper extends BaseMapper<Note> {

    /**
     * 按小节 ID分页查询笔记。
     *
     * @param p 为本次数据库查询指定页码和页大小的分页对象
     * @param userId 用户 ID
     * @param courseId 课程 ID
     * @param sectionId 小节 ID
     * @return 笔记的分页结果
     */
    Page<Note> queryNotePageBySectionId(
            Page<Note> p,
            @Param("userId") Long userId,
            @Param("courseId") Long courseId,
            @Param("sectionId")Long sectionId);

    /**
     * 查询笔记收藏情况。
     *
     * @param id 笔记 ID
     * @return 笔记gathers的数值集合
     */
    @Select("SELECT user_id FROM note WHERE gathered_note_id = #{id}")
    Set<Long> queryNoteGathers(Long id);
}

