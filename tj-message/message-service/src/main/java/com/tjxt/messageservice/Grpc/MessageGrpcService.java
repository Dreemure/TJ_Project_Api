package com.tjxt.messageservice.Grpc;

import com.google.protobuf.Empty;
import com.tjxt.messageapi.proto.CreateInboxNoticeRequest;
import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Service.ISmsService;
import com.tjxt.messageservice.Service.IUserInboxService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 消息 gRPC 入口，复用短信发送和站内通知业务层。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MessageGrpcService extends MessageServiceGrpc.MessageServiceImplBase {

    private final ISmsService smsService;

    private final IUserInboxService inboxService;

    /**
     * 同步发送短信（业务异常/发送失败由 {@code SmsServiceImpl} 抛出，这里统一转成 gRPC 错误码）
     *
     * @param request 短信信息的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void sendMessage(com.tjxt.messageapi.proto.SmsInfoDTO request,
                            StreamObserver<Empty> responseObserver) {
        // 先取出模板代号：它比手机号更适合放进日志，既能定位问题又不会把用户隐私写进日志
        String templateCode = request.getTemplateCode();
        try {
            smsService.sendMessage(toDto(request));
            // 该 RPC 的返回值是 google.protobuf.Empty，业务结果（成功/重试耗尽）只能靠错误码表达
            responseObserver.onNext(Empty.getDefaultInstance());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "sendMessage", "templateCode=" + templateCode, e);
        }
    }

    /**
     * 仅写入 user_inbox，不发送短信等外部通道消息。
     * <p>收件人无效时跳过；空跳转参数由协议默认值还原为 NULL。
     * @param request 创建inbox通知的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void createInboxNotice(CreateInboxNoticeRequest request,
                                  StreamObserver<Empty> responseObserver) {
        Long userId = request.getUserId();
        String bizType = request.getBizType();
        String bizExt = request.getBizExt();
        try {
            inboxService.createInboxNotice(
                    userId,
                    request.getType(),
                    request.getTitle(),
                    request.getContent(),
                    // bizId=0 是契约里的"无跳转目标"，落库写 NULL
                    request.getBizId() == 0L ? null : request.getBizId(),
                    // bizType="" 同上；注意 proto3 的 string 不会是 null，所以只需判空白
                    bizType == null || bizType.isBlank() ? null : bizType,
                    // bizExt="" 同上：空串按「没有附加参数」处理
                    bizExt == null || bizExt.isBlank() ? null : bizExt);
            responseObserver.onNext(Empty.getDefaultInstance());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "createInboxNotice", "userId=" + userId, e);
        }
    }

    /**
     * proto → 业务 DTO。
     *
     * <p>proto3 的 {@code repeated} / {@code map} 字段访问器不会返回 null，但这里仍然兜底：
     * 业务侧（{@code AliSmsHandler} 的 {@code StringUtils.join}/{@code JsonUtils.toJsonStr}）
     * 会直接遍历这两个字段，空集合比 null 更能避免 NPE，同时保留"无参数模板"的语义。</p>
     *
     * <p>proto 生成的集合是不可变视图，这里复制成标准可变集合，避免下游无意中依赖 protobuf 的实现类型。</p>
     */
    private SmsInfoDTO toDto(com.tjxt.messageapi.proto.SmsInfoDTO proto) {
        SmsInfoDTO dto = new SmsInfoDTO();
        if (proto == null) {
            // gRPC 框架不会传 null，保留防御性分支，避免将来被单测/内部调用复用时踩空
            return dto;
        }
        // proto3 的 string 字段不允许为 null，缺省语义就是空串，直接透传即可
        dto.setTemplateCode(proto.getTemplateCode());
        List<String> phones = proto.getPhonesList();
        dto.setPhones(phones == null ? new ArrayList<>() : new ArrayList<>(phones));
        Map<String, String> templateParams = proto.getTemplateParamsMap();
        dto.setTemplateParams(templateParams == null ? new HashMap<>() : new HashMap<>(templateParams));
        return dto;
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     *
     * @param paramDesc 仅用于日志定位的参数描述，如 {@code "templateCode=VERIFY_CODE"} / {@code "userId=1"}
     */
    private void onError(StreamObserver<?> responseObserver, String method, String paramDesc, Exception e) {
        log.error("gRPC 服务端处理失败：{}, {}", method, paramDesc, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
