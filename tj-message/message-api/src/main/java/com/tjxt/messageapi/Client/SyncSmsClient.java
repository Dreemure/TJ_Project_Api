package com.tjxt.messageapi.Client;

import com.tjxt.messageApi.proto.MessageServiceGrpc;
import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class SyncSmsClient {

    private final MessageServiceGrpc.MessageServiceBlockingStub stub;

    @SuppressWarnings("ResultOfMethodCallIgnored")
    public void sendMessage(SmsInfoDTO sms) {
        stub.sendMessage(toProto(sms));
    }

    private com.tjxt.messageApi.proto.SmsInfoDTO toProto(SmsInfoDTO s) {
        return com.tjxt.messageApi.proto.SmsInfoDTO.newBuilder()
                .setTemplateCode(s.getTemplateCode())
                .addAllPhones(s.getPhones())
                .putAllTemplateParams(s.getTemplateParams())
                .build();
    }
}