package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Entity.Note;
import com.tjxt.tjlearning.Model.Dto.NoteFormDTO;
import com.tjxt.tjlearning.Model.Query.NoteAdminPageQuery;
import com.tjxt.tjlearning.Model.Query.NotePageQuery;
import com.tjxt.tjlearning.Model.Vo.NoteAdminDetailVO;
import com.tjxt.tjlearning.Model.Vo.NoteAdminVO;
import com.tjxt.tjlearning.Model.Vo.NoteVO;

/**
 * <p>
 *  服务类
 * </p>
 */
public interface INoteService extends IService<Note> {

    /**
     * 保存笔记。
     *
     * @param noteDTO 调用方传入的笔记表单数据
     */
    void saveNote(NoteFormDTO noteDTO);

    /**
     * 为当前用户收藏指定学习笔记。
     *
     * @param id 学习笔记 ID
     */
    void gatherNote(Long id);

    /**
     * 取消当前用户对指定笔记的收藏。
     *
     * @param id 学习笔记 ID
     */
    void removeGatherNote(Long id);

    /**
     * 更新笔记。
     *
     * @param noteDTO 调用方传入的笔记表单数据
     */
    void updateNote(NoteFormDTO noteDTO);

    /**
     * 分页查询笔记。
     *
     * @param query 分页和筛选条件
     * @return 笔记的分页结果
     */
    PageDTO<NoteVO> queryNotePage(NotePageQuery query);

    /**
     * 按管理端条件分页查询学习笔记。
     *
     * @param query 分页和筛选条件
     * @return 笔记管理端的分页结果
     */
    PageDTO<NoteAdminVO> queryNotePageForAdmin(NoteAdminPageQuery query);

    /**
     * 读取管理端所需的笔记详情。
     *
     * @param id 学习笔记 ID
     * @return 笔记管理端明细
     */
    NoteAdminDetailVO queryNoteDetailForAdmin(Long id);

    /**
     * 修改学习笔记的隐藏状态。
     *
     * @param id 学习笔记 ID
     * @param hidden 是否隐藏
     */
    void hiddenNote(Long id, boolean hidden);

    /**
     * 删除当前用户自己的学习笔记。
     *
     * @param id 学习笔记 ID
     */
    void removeMyNote(Long id);
}
