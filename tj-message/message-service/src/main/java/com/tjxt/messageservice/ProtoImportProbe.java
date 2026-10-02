package com.tjxt.messageservice;

import com.tjxt.messageApi.proto.SmsInfoDTO;
import com.tjxt.messageApi.proto.MessageServiceGrpc;

/**
 * 临时探针：验证 message-service 能否引用 message-api 的 proto 生成类与 gRPC Stub。
 */
public class ProtoImportProbe {
    SmsInfoDTO dto = SmsInfoDTO.getDefaultInstance();
    MessageServiceGrpc.MessageServiceBlockingStub stub = null;
}
