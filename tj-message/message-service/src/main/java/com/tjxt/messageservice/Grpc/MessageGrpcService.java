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
 * 消息服务 gRPC 服务端实现（MessageService）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code MessageServiceImplBase}（它实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。</p>
 *
 * <p><b>与客户端的分工</b>：{@code SyncSmsClient} 负责业务 DTO → proto 的转换，
 * 本类负责反向的 proto → 业务 DTO，**不做降级**（失败就返回 gRPC 错误码，由调用方决定怎么兜底）。</p>
 *
 * <p><b>包名与其它服务不同</b>：本契约的 {@code java_package} 是 {@code com.tjxt.messageapi.proto}，
 * 而不是其它服务共用的 {@code com.tjxt.tjmicroservice.proto}，所以这里 import 的 proto 类
 * 全部来自 {@code message-api} 模块自己的生成源码，不要照抄 {@code LearningGrpcService} 的 import。</p>
 *
 * <p><b>为什么只做转发</b>：短信模板查询、平台优先级排序、失败重试都在 {@code SmsServiceImpl#sendMessage}
 * 里，gRPC 侧再写一遍就会和 REST 侧（{@code SmsController}）跑出两套逻辑，所以这里只做协议转换后调用它。
 * 同理 {@code createInboxNotice} 只做 proto → Service 的转换，落库口径统一在
 * {@code UserInboxServiceImpl#createInboxNotice} 一处维护。</p>
 *
 * <p><b>本类承载两个方向的 RPC</b>：{@code sendMessage}（消息<b>出去</b>：站内信/短信）
 * 与 {@code createInboxNotice}（消息<b>进来</b>：别的服务在业务事件发生时写入一条站内通知）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MessageGrpcService extends MessageServiceGrpc.MessageServiceImplBase {

    private final ISmsService smsService;

    private final IUserInboxService inboxService;

    /** 同步发送短信（业务异常/发送失败由 {@code SmsServiceImpl} 抛出，这里统一转成 gRPC 错误码） */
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
     * 写入一条站内通知（事件驱动型：别的服务在业务事件发生时调用，例如"有人赞了你的笔记"）。
     *
     * <p><b>★ 只落 user_inbox，不发送任何外部通道消息</b>：它和 {@code sendMessage}（发短信）
     * 是两件事。事件方只负责"发生了一件事"，要不要顺便发短信是通知策略，不该由事件方决定，
     * 所以这里不触发短信。</p>
     *
     * <p><b>0 / "" 到 NULL 的翻译为什么放在 gRPC 这一层</b>：proto3 的标量字段没有 null 的概念，
     * 契约只能用 0 与 "" 表达"没有跳转目标"；而数据库里"没有目标"就是 NULL
     * （见 {@code user_inbox.biz_id / biz_type} 都可空）。转换放在协议边界上，
     * 下游的 Service 与前端就只需要理解一种表示法（null = 无目标），不必到处判 0/""。</p>
     *
     * <p><b>为什么收件人非法不返回错误码</b>：{@code IUserInboxService#createInboxNotice}
     * 对 userId 非法只记 warn 后就返回，本方法照常回 Empty（成功）。调用方是 best-effort 的事件链路，
     * 让它为一个"本来就该丢掉"的通知去处理错误分支没有意义。</p>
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
