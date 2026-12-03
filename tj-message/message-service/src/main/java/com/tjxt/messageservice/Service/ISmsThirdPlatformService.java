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

    /**
     * 查询可用于发送短信的第三方平台配置。
     *
     * @return 短信第三方平台列表
     */
    List<SmsThirdPlatform> queryAllPlatform();

    /**
     * 保存短信第三方平台。
     *
     * @param thirdPlatformDTO 调用方传入的短信第三方平台表单数据
     * @return 查询得到或新生成的标识
     */
    Long saveSmsThirdPlatform(SmsThirdPlatformFormDTO thirdPlatformDTO);

    /**
     * 更新短信第三方平台。
     *
     * @param thirdPlatformDTO 调用方传入的短信第三方平台表单数据
     */
    void updateSmsThirdPlatform(SmsThirdPlatformFormDTO thirdPlatformDTO);

    /**
     * 查询短信第三方platforms。
     *
     * @param query 分页和筛选条件
     * @return 短信第三方平台的分页结果
     */
    PageDTO<SmsThirdPlatformDTO> querySmsThirdPlatforms(SmsThirdPlatformPageQuery query);

    /**
     * 查询短信第三方平台。
     *
     * @param id 短信第三方平台 ID
     * @return 短信第三方平台
     */
    SmsThirdPlatformDTO querySmsThirdPlatform(Long id);
}

