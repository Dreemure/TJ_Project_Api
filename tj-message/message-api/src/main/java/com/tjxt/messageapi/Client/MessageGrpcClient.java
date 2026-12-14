package com.tjxt.messageapi.Client;

import com.tjxt.messageapi.proto.CreateInboxNoticeRequest;
import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Utils.AsyncTasks;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 发送站内通知的 gRPC 客户端。
 * <p>同步写入失败会抛异常，调用方按业务需要记录并忽略，不能将失败当成发送成功；
 * 异步写入（{@link #createInboxNoticeAsync}）在后台虚拟线程投递并内部消化异常，适用于旁路通知。</p>
 */
@Slf4j
public class MessageGrpcClient {

    /**
     * 自动注入 Stub（由 {@code MessageClientConfiguration} 通过 {@code @ImportGrpcClients} 注册）。
     */
    private final MessageServiceGrpc.MessageServiceBlockingV2Stub stub;

    /**
     * 异步投递站内通知所使用的执行器（默认虚拟线程执行器，未配置时退回当前线程）。
     */
    private final Executor asyncExecutor;

    /**
     * 兼容已有单参调用：异步执行器默认退回 {@code Runnable::run}。
     */
    public MessageGrpcClient(MessageServiceGrpc.MessageServiceBlockingV2Stub stub) {
        this(stub, Runnable::run);
    }

    /**
     * 完整构造器：指定异步投递所用的执行器。
     */
    public MessageGrpcClient(MessageServiceGrpc.MessageServiceBlockingV2Stub stub, Executor asyncExecutor) {
        this.stub = Objects.requireNonNull(stub, "stub must not be null");
        this.asyncExecutor = asyncExecutor != null ? asyncExecutor : Runnable::run;
    }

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

    /**
     * 异步写入单个收件人的站内通知（best-effort）。
     * <p>通过 {@link AsyncTasks#runAsync(Runnable, Executor)} 在后台执行器投递并透传线程上下文；
     * 内部捕获所有 {@link Throwable} 仅记录 warn 日志，绝不向调用方或返回的 Future 抛出异常。</p>
     *
     * @param userId  收件人用户id
     * @param type    通知类型
     * @param title   通知标题
     * @param content 通知内容
     * @param bizId   跳转目标的业务id，可为 null
     * @param bizType 跳转目标的业务类型，可为 null
     * @param bizExt  跳转目标的附加参数，可为 null
     * @return 投递任务 Future（即使下游异常也会正常完成）
     */
    public CompletableFuture<Void> createInboxNoticeAsync(Long userId, Integer type, String title, String content,
                                                          Long bizId, String bizType, String bizExt) {
        try {
            return AsyncTasks.runAsync(() -> {
                try {
                    createInboxNotice(userId, type, title, content, bizId, bizType, bizExt);
                } catch (Throwable t) {
                    log.warn("异步写入站内通知失败（不影响主流程）：userId={}, type={}, bizId={}, bizType={}",
                            userId, type, bizId, bizType, t);
                }
            }, asyncExecutor);
        } catch (Throwable t) {
            log.warn("提交异步站内通知任务失败（不影响主流程）：userId={}, type={}, bizId={}, bizType={}",
                    userId, type, bizId, bizType, t);
            return CompletableFuture.completedFuture(null);
        }
    }
}
