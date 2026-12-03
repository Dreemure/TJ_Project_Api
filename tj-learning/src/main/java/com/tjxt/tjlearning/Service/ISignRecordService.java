package com.tjxt.tjlearning.Service;

import com.tjxt.tjlearning.Model.Vo.SignResultVO;

/**
 * 定义签到记录业务的服务契约。
 */
public interface ISignRecordService {

    /**
     * 新增签到记录。
     *
     * @return 签到结果
     */
    SignResultVO addSignRecords();

    /**
     * 查询签到记录。
     *
     * @return byte
     */
    Byte[] querySignRecords();

}
