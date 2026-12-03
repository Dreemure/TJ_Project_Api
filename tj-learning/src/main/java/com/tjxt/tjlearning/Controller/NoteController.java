package com.tjxt.tjlearning.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Model.Dto.NoteFormDTO;
import com.tjxt.tjlearning.Model.Query.NotePageQuery;
import com.tjxt.tjlearning.Model.Vo.NoteVO;
import com.tjxt.tjlearning.Service.INoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 提供笔记相关的 HTTP 接口。
 */
@Tag(name = "学习笔记相关接口")
@RestController
@RequiredArgsConstructor
@RequestMapping("/v2/notes")
public class NoteController {

    private final INoteService noteService;

    /**
     * 保存笔记。
     *
     * @param noteDTO 调用方传入的笔记表单数据
     */
    @Operation(description = "新增笔记")
    @PostMapping
    public void saveNote(@RequestBody NoteFormDTO noteDTO) {
        noteService.saveNote(noteDTO);
    }

    /**
     * 收藏当前课程笔记。
     *
     * @param id 笔记id
     */
    @Operation(description = "采集笔记")
    @PostMapping("/gathers/{id}")
    public void gatherNote(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id) {
        noteService.gatherNote(id);
    }

    /**
     * 取消对当前课程笔记的收藏。
     *
     * @param id 笔记id
     */
    @Operation(description = "取消采集笔记")
    @DeleteMapping("/gathers/{id}")
    public void removeGatherNote(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id) {
        noteService.removeGatherNote(id);
    }

    /**
     * 更新笔记。
     *
     * @param id 笔记id
     * @param noteDTO 调用方传入的笔记表单数据
     */
    @Operation(description = "更新笔记")
    @PutMapping("/{id}")
    public void updateNote(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id,
            @RequestBody NoteFormDTO noteDTO) {
        noteDTO.setId(id);
        noteService.updateNote(noteDTO);
    }

    /**
     * 删除当前用户自己的学习笔记。
     *
     * @param id 笔记id
     */
    @Operation(description = "删除我的笔记")
    @DeleteMapping("/{id}")
    public void removeMyNote(@Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id) {
        noteService.removeMyNote(id);
    }

    /**
     * 分页查询笔记。
     *
     * @param query 分页和筛选条件
     * @return 笔记的分页结果
     */
    @Operation(description = "用户端分页查询笔记")
    @GetMapping("/page")
    public PageDTO<NoteVO> queryNotePage(@Valid NotePageQuery query) {
        return noteService.queryNotePage(query);
    }
}

