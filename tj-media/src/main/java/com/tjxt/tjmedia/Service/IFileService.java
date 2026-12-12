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

    /**
     * 上传文件。
     *
     * @param file 客户端提交的上传文件
     * @return 文件
     */
    FileDTO uploadFile(MultipartFile file);

    /**
     * 读取文件信息。
     *
     * @param id 文件 ID
     * @return 文件
     */
    FileDTO getFileInfo(Long id);

    /**
     * 删除文件：员工可删全部，其他人只能删自己上传的。
     *
     * @param id 文件 ID
     */
    void deleteFile(Long id);
}
