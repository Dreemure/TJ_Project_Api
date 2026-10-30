package com.tjxt.messageapi.Client;

import com.tjxt.messageapi.proto.CreateInboxNoticeRequest;
import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.tjcommon.Exceptions.CommonException;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 消息服务 gRPC 客户端封装（<b>写入方向</b>：别的服务 → tj-message）。
 *
 * <p><b>职责</b>：把业务参数转成 {@code CreateInboxNoticeRequest} 并调用 {@code MessageService}，
 * 供其它微服务在<b>业务事件发生时</b>写入一条站内通知（例如 tj-remark 的「有人赞了你的内容」）。
 * 与它并列的 {@link SyncSmsClient} 是反方向（tj-message → 外部通道，发短信）。</p>
 *
 * <p><b>Stub 从哪来</b>：本模块的 {@code MessageClientConfiguration} 用
 * {@code @ImportGrpcClients(target = "message-service", ...)} 把
 * {@code MessageServiceBlockingV2Stub} 注册成 Bean（通道名 = 目标服务名，
 * 地址在 Nacos 的 {@code spring.grpc.client.channel.message-service.target}），
 * 本类只负责包一层，不做任何连接管理。</p>
 *
 * <p><b>★ 为什么失败要抛异常，而不是像 {@code RemarkGrpcClient} 那样降级成默认值</b>：
 * 这是一个<b>写</b>操作。查询类接口失败返回"空/0"最多让页面少显示一个数字，
 * 而写操作静默失败会让调用方<b>以为通知已经发出去了</b> —— 那正好是本类要避免的事。
 * 调用方（事件链路）本来就应该按 best-effort 处理：自己 try/catch 后记 warn，
 * 这样"通知没写成功"在调用方的日志里是可见的，而不是被客户端吞掉。
 * 这与 {@link SyncSmsClient#sendMessage} 的选择一致（同步短信同样抛 {@link CommonException}）。</p>
 *
 * <p><b>用法</b>（调用方需自行保证 best-effort，不要让它影响主流程）：
 * <pre>{@code
 * try {
 *     messageGrpcClient.createInboxNotice(authorId, 1, "收到新的点赞", "有人赞了你的笔记", noteId, "NOTE");
 * } catch (Exception e) {
 *     log.warn("发送点赞通知失败，已忽略", e);
 * }
 * }</pre>
 */
@Slf4j
@RequiredArgsConstructor
public class MessageGrpcClient {

    /**
     * 自动注入 Stub（由 {@code MessageClientConfiguration} 通过 {@code @ImportGrpcClients} 注册）。
     */
    private final MessageServiceGrpc.MessageServiceBlockingV2Stub stub;

    /**
     * 写入一条站内通知（含可空的跳转目标）。
     *
     * <p><b>契约</b>：</p>
     * <ul>
     *   <li>{@code userId} 是<b>收件人</b>（被通知的人），不是触发事件的人；为空或 &le; 0 时
     *       服务端只记一条 warn 后安静返回（不写库、也不报错）—— 调用方无需为它做特殊处理。</li>
     *   <li>{@code bizId} / {@code bizType} 是<b>可空的跳转目标</b>（前端点开这条消息跳到哪）。
     *       只给其中一个没有意义：前端按「两个都有值才跳转」处理。这里的 {@code null}
     *       在协议层会被翻译成 0 / ""（proto3 的标量没有 null），服务端再写回数据库的 NULL。</li>
     *   <li>{@code type} 取值同 tj-message 的 {@code NoticeType}：
     *       {@code 0}系统 / {@code 1}笔记 / {@code 2}问答 / {@code 3}其它 / {@code 4}私信；
     *       传 {@code null} 时服务端按系统通知(0)处理（注意 user_inbox.type 的库默认值是 4=私信，
     *       不显式给值会被当成私信，所以这里不要依赖数据库默认值）。</li>
     * </ul>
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
