package com.tjxt.messageservice.Grpc;

import com.google.protobuf.Empty;
import com.tjxt.messageApi.proto.MessageServiceGrpc;
import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Service.ISmsService;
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
 * <p><b>包名与其它服务不同</b>：本契约的 {@code java_package} 是 {@code com.tjxt.messageApi.proto}，
 * 而不是其它服务共用的 {@code com.tjxt.tjmicroservice.proto}，所以这里 import 的 proto 类
 * 全部来自 {@code message-api} 模块自己的生成源码，不要照抄 {@code LearningGrpcService} 的 import。</p>
 *
 * <p><b>为什么只做转发</b>：短信模板查询、平台优先级排序、失败重试都在 {@code SmsServiceImpl#sendMessage}
 * 里，gRPC 侧再写一遍就会和 REST 侧（{@code SmsController}）跑出两套逻辑，所以这里只做协议转换后调用它。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MessageGrpcService extends MessageServiceGrpc.MessageServiceImplBase {

    private final ISmsService smsService;

    /** 同步发送短信（业务异常/发送失败由 {@code SmsServiceImpl} 抛出，这里统一转成 gRPC 错误码） */
    @Override
    public void sendMessage(com.tjxt.messageApi.proto.SmsInfoDTO request,
                            StreamObserver<Empty> responseObserver) {
        // 先取出模板代号：它比手机号更适合放进日志，既能定位问题又不会把用户隐私写进日志
        String templateCode = request.getTemplateCode();
        try {
            smsService.sendMessage(toDto(request));
            // 该 RPC 的返回值是 google.protobuf.Empty，业务结果（成功/重试耗尽）只能靠错误码表达
            responseObserver.onNext(Empty.getDefaultInstance());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "sendMessage", templateCode, e);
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
    private SmsInfoDTO toDto(com.tjxt.messageApi.proto.SmsInfoDTO proto) {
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
     * @param templateCode 仅用于日志定位
     */
    private void onError(StreamObserver<?> responseObserver, String method, String templateCode, Exception e) {
        log.error("gRPC 服务端处理失败：{}, templateCode={}", method, templateCode, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
