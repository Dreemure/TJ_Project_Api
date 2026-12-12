package com.tjxt.tjmedia.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmedia.Config.PlatformProperties;
import com.tjxt.tjmedia.Entity.File;
import com.tjxt.tjmedia.Enums.FileErrorInfo;
import com.tjxt.tjmedia.Enums.FileStatus;
import com.tjxt.tjmedia.Mapper.FileMapper;
import com.tjxt.tjmedia.Model.Dto.FileDTO;
import com.tjxt.tjmedia.Service.IFileService;
import com.tjxt.tjmedia.Storage.IFileStorage;
import com.tjxt.tjmedia.Utils.FileAccessGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * <p>
 * 文件表，可以是普通文件、图片等 服务实现类
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileServiceImpl extends ServiceImpl<FileMapper, File> implements IFileService {

    private final IFileStorage fileStorage;
    private final PlatformProperties properties;
    private final FileAccessGuard fileAccessGuard;

    @Override
    public FileDTO uploadFile(MultipartFile file) {
        // 1.获取文件名称
        String originalFilename = file.getOriginalFilename();
        // 2.生成新文件名
        String filename = generateNewFileName(originalFilename);
        // 3.获取文件流
        InputStream inputStream;
        try {
            inputStream = file.getInputStream();
        } catch (IOException e) {
            throw new CommonException("文件读取异常", e);
        }
        // 4.上传文件
        String requestId = fileStorage.uploadFile(filename, inputStream, file.getSize());
        // 5.写入数据库
        File fileInfo;
        try {
            fileInfo = new File();
            fileInfo.setFilename(originalFilename);
            fileInfo.setKey(filename);
            fileInfo.setStatus(FileStatus.UPLOADED);
            fileInfo.setRequestId(requestId);
            fileInfo.setPlatform(properties.getFile());
            // 上传者即当前登录用户；内部调用拿不到用户时留空，不影响上传
            fileInfo.setUserId(UserContext.getUser());
            save(fileInfo);
        } catch (Exception e) {
            log.error("文件信息保存异常", e);
            fileStorage.deleteFile(filename);
            throw new DbException(FileErrorInfo.Msg.FILE_UPLOAD_ERROR);
        }
        // 6.返回
        FileDTO fileDTO = new FileDTO();
        fileDTO.setId(fileInfo.getId());
        fileDTO.setPath(fileInfo.getPlatform().getPath() + filename);
        fileDTO.setFilename(originalFilename);
        return fileDTO;
    }

    @Override
    public FileDTO getFileInfo(Long id) {
        File file = getById(id);
        if (file == null) {
            return null;
        }
        return FileDTO.of(file.getId(), file.getFilename(), file.getPlatform().getPath() + file.getKey());
    }

    @Override
    public void deleteFile(Long id) {
        File file = getById(id);
        if (file == null) {
            return;
        }
        // 员工可删全部；其他人只能删自己的，无归属（NULL）的仅员工可删
        fileAccessGuard.requireDelete(file.getUserId());
        removeById(id);
    }

    private String generateNewFileName(String originalFilename) {
        // 1.获取后缀
        String suffix = StringUtils.subAfter(originalFilename, ".", true);
        // 2.生成新文件名
        return UUID.randomUUID().toString().replace("-", "") + "." + suffix;
    }
}
