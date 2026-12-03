package com.tjxt.messageapi.Client;

import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.tjcommon.Exceptions.CommonException;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;

/**
 * 封装与同步短信交互的客户端调用。
 */
@RequiredArgsConstructor
public class SyncSmsClient {

    private final MessageServiceGrpc.MessageServiceBlockingV2Stub stub;

    /**
     * 同步发送短信。
     *
     * <p><b>为什么这里不像其它 *GrpcClient 那样"降级返回默认值"</b>：同步短信的语义就是"我必须知道到底发出去没有"，
     * 静默吞掉失败会让调用方以为短信已发。因此失败统一包成业务异常抛出。</p>
     *
     * <p><b>为什么要 catch 两种异常</b>：google 的生成的 Stub 分两类 ——
     * {@code BlockingV2Stub} 抛的是 <b>checked 的 {@link StatusException}</b>，
     * 而老的 {@code BlockingStub} 抛 {@link StatusRuntimeException}（unchecked）。两个都兜住才不会漏。</p>
     * @param sms 调用方传入的短信信息数据
     */
    @SuppressWarnings("ResultOfMethodCallIgnored")
    public void sendMessage(SmsInfoDTO sms) {
        try {
            stub.sendMessage(toProto(sms));
        } catch (StatusException | StatusRuntimeException e) {
            // 包装成项目业务异常，避免把 io.grpc 的传输异常泄漏到业务代码里
            throw new CommonException("短信发送失败", e);
        }
    }

    private com.tjxt.messageapi.proto.SmsInfoDTO toProto(SmsInfoDTO s) {
        return com.tjxt.messageapi.proto.SmsInfoDTO.newBuilder()
                .setTemplateCode(s.getTemplateCode())
                .addAllPhones(s.getPhones())
                .putAllTemplateParams(s.getTemplateParams())
                .build();
    }
}