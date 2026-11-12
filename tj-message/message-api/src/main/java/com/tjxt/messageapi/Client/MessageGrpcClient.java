package com.tjxt.messageapi.Client;

import com.tjxt.messageapi.proto.CreateInboxNoticeRequest;
import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.tjcommon.Exceptions.CommonException;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 发送站内通知的 gRPC 客户端。
 * <p>写入失败会抛异常，调用方按业务需要记录并忽略，不能将失败当成发送成功。
 */
@Slf4j
@RequiredArgsConstructor
public class MessageGrpcClient {

    /**
     * 自动注入 Stub（由 {@code MessageClientConfiguration} 通过 {@code @ImportGrpcClients} 注册）。
     */
    private final MessageServiceGrpc.MessageServiceBlockingV2Stub stub;

    /**
     * 写入单个收件人的站内通知。
     * <p>收件人无效时跳过；type 为空按系统通知处理。
     * <p>bizId/bizType 共同决定跳转目标，bizExt 携带小节等附加定位参数。
     *
     * @param userId  收件人用户id（必填，&le;0 时服务端跳过）
     * @param type    通知类型，取值同 {@code NoticeType}；为 null 时服务端按 0（系统通知）处理
     * @param title   通知标题
     * @param content 通知内容
     * @param bizId   跳转目标的业务id，可为 null（null = 不跳转）
     * @param bizType 跳转目标的业务类型（如 {@code "NOTE"} / {@code "QA"}），可为 null（null = 不跳转）
     * @param bizExt  跳转目标的**附加参数**，可为 null（null = 不需要）。
     *                有些落点要两个值才定位得准（如学习页需要课程id + 小节id），
     *                主 id 放 bizId、第二个值放这里，怎么解释由 bizType 决定。
     * @throws CommonException 调用失败（网络/服务端错误/服务不可用）时抛出，调用方自行决定是否忽略
     */
    public void createInboxNotice(Long userId, Integer type, String title, String content,
                                  Long bizId, String bizType, String bizExt) {
        try {
            stub.createInboxNotice(CreateInboxNoticeRequest.newBuilder()
                    // proto3 的标量字段不接受 null：在协议边界上把 null 翻译成约定值（0 / ""），
                    // 服务端再把它们还原成数据库的 NULL。翻译只在这一处做，下游不必到处判空。
                    .setUserId(userId == null ? 0L : userId)
                    .setType(type == null ? 0 : type)
                    .setTitle(title == null ? "" : title)
                    .setContent(content == null ? "" : content)
                    .setBizId(bizId == null ? 0L : bizId)
                    .setBizType(bizType == null ? "" : bizType)
                    .setBizExt(bizExt == null ? "" : bizExt)
                    .build());
        } catch (StatusException | StatusRuntimeException e) {
            // 与 SyncSmsClient 同样的处理：包成项目业务异常，避免把 io.grpc 的传输异常泄漏到业务代码里。
            // 生成 Stub 分两类 —— BlockingV2Stub 抛 checked 的 StatusException，
            // 老的 BlockingStub 抛 unchecked 的 StatusRuntimeException，两个都兜住才不会漏。
            log.error("写入站内通知失败：userId={}, type={}, bizId={}, bizType={}", userId, type, bizId, bizType, e);
            throw new CommonException("站内通知写入失败", e);
        }
    }
}
