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

@Tag(name = "学习笔记相关接口")
@RestController
@RequiredArgsConstructor
@RequestMapping("/v2/notes")
public class NoteController {

    private final INoteService noteService;

    @Operation(description = "新增笔记")
    @PostMapping
    public void saveNote(@RequestBody NoteFormDTO noteDTO) {
        noteService.saveNote(noteDTO);
    }

    @Operation(description = "采集笔记")
    @PostMapping("/gathers/{id}")
    public void gatherNote(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id) {
        noteService.gatherNote(id);
    }

    @Operation(description = "取消采集笔记")
    @DeleteMapping("/gathers/{id}")
    public void removeGatherNote(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id) {
        noteService.removeGatherNote(id);
    }

    @Operation(description = "更新笔记")
    @PutMapping("/{id}")
    public void updateNote(
            @Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id,
            @RequestBody NoteFormDTO noteDTO) {
        noteDTO.setId(id);
        noteService.updateNote(noteDTO);
    }

    @Operation(description = "删除我的笔记")
    @DeleteMapping("/{id}")
    public void removeMyNote(@Parameter(description = "笔记id", example = "1") @PathVariable("id") Long id) {
        noteService.removeMyNote(id);
    }

    @Operation(description = "用户端分页查询笔记")
    @GetMapping("/page")
    public PageDTO<NoteVO> queryNotePage(@Valid NotePageQuery query) {
        return noteService.queryNotePage(query);
    }
}

