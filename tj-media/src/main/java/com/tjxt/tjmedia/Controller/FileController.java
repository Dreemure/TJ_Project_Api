package com.tjxt.tjmedia.Controller;

import com.tjxt.tjmedia.Model.Dto.FileDTO;
import com.tjxt.tjmedia.Service.IFileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 * 文件表，可以是普通文件、图片等 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/files")
@Tag(name = "媒资管理相关接口")
@RequiredArgsConstructor
public class FileController {

    private final IFileService fileService;

    /**
     * 上传文件。
     *
     * @param file 文件数据
     * @return 文件
     */
    @Operation(summary = "上传文件")
    @PostMapping
    public FileDTO uploadFile(
            @Parameter(description = "文件数据") @RequestParam("file") MultipartFile file) {
        return fileService.uploadFile(file);
    }

    /**
     * 获取文件信息。
     *
     * @param id 文件id
     * @return 文件
     */
    @Operation(summary = "获取文件信息")
    @GetMapping("/{id}")
    public FileDTO getFileInfo(
            @Parameter(description = "文件id", example = "1") @PathVariable("id") Long id) {
        return fileService.getFileInfo(id);
    }

    /**
     * 删除文件。
     *
     * @param id 文件id
     */
    @Operation(summary = "删除文件")
    @DeleteMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public void deleteFileById(
            @Parameter(description = "文件id", example = "1") @PathVariable("id") Long id) {
        fileService.deleteFile(id);
    }
}
