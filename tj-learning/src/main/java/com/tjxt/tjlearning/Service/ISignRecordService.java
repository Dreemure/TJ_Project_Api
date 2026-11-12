package com.tjxt.tjlearning.Service;

import com.tjxt.tjlearning.Model.Vo.SignResultVO;

public interface ISignRecordService {

    SignResultVO addSignRecords();

    Byte[] querySignRecords();

}
