package com.tjxt.tjlearning.Controller;


import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Model.Query.NoteAdminPageQuery;
import com.tjxt.tjlearning.Model.Vo.NoteAdminDetailVO;
import com.tjxt.tjlearning.Model.Vo.NoteAdminVO;
import com.tjxt.tjlearning.Service.INoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "学习笔记相关接口")
@RestController
@RequiredArgsConstructor
@RequestMapping("/v2/admin/notes")
public class NoteAdminController {

    private final INoteService noteService;

    @Operation(description = "管理端分页查询笔记")
    @GetMapping("/page")
    public PageDTO<NoteAdminVO> queryNotePageForAdmin(NoteAdminPageQuery query) {
        return noteService.queryNotePageForAdmin(query);
    }

    @Operation(description = "管理端查询笔记详情")
    @GetMapping("/{id}")
    public NoteAdminDetailVO queryNoteDetailForAdmin(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id) {
        return noteService.queryNoteDetailForAdmin(id);
    }

    @Operation(description = "隐藏指定笔记")
    @PutMapping("/{id}/hidden/{hidden}")
    public void hiddenNote(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id,
            @Parameter(description = "是否隐藏", example = "false") @PathVariable("hidden") Boolean hidden) {
        noteService.hiddenNote(id, hidden);
    }
}
