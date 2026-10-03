package com.tjxt.messageservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.messageservice.Entity.SmsThirdPlatform;
import com.tjxt.messageservice.Model.Dto.SmsThirdPlatformDTO;
import com.tjxt.messageservice.Model.Dto.SmsThirdPlatformFormDTO;
import com.tjxt.messageservice.Model.Query.SmsThirdPlatformPageQuery;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

import java.util.List;

/**
 * <p>
 * 第三方云通讯平台 服务类
 * </p>
 */
public interface ISmsThirdPlatformService extends IService<SmsThirdPlatform> {

    List<SmsThirdPlatform> queryAllPlatform();

    Long saveSmsThirdPlatform(SmsThirdPlatformFormDTO thirdPlatformDTO);

    void updateSmsThirdPlatform(SmsThirdPlatformFormDTO thirdPlatformDTO);

    PageDTO<SmsThirdPlatformDTO> querySmsThirdPlatforms(SmsThirdPlatformPageQuery query);

    SmsThirdPlatformDTO querySmsThirdPlatform(Long id);
}

