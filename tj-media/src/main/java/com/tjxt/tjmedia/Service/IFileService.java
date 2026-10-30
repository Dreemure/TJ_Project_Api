package com.tjxt.tjmedia.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjmedia.Entity.File;
import com.tjxt.tjmedia.Model.Dto.FileDTO;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 * 文件表，可以是普通文件、图片等 服务类
 * </p>
 */
public interface IFileService extends IService<File> {

    FileDTO uploadFile(MultipartFile file);

    FileDTO getFileInfo(Long id);
}
