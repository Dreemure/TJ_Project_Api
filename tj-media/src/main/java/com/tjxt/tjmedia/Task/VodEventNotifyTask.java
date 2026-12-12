package com.tjxt.tjmedia.Task;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.aliyun.mns.client.CloudAccount;
import com.aliyun.mns.client.CloudQueue;
import com.aliyun.mns.client.MNSClient;
import com.aliyun.mns.common.ServiceException;
import com.aliyun.mns.model.Message;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjmedia.Config.AliProperties;
import com.tjxt.tjmedia.Entity.Media;
import com.tjxt.tjmedia.Service.IMediaService;
import com.tjxt.tjmedia.Storage.IMediaStorage;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * <p>
 * 点播（VOD）事件通知消费任务：从 MNS 队列长轮询拉取事件，转码完成后回写媒资信息。
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VodEventNotifyTask {

    /* 事件体中的事件类型字段 */
    private static final String FIELD_EVENT_TYPE = "EventType";
    /* 事件体中的视频唯一标识字段 */
    private static final String FIELD_VIDEO_ID = "VideoId";
    /* 「MNS 不可用」告警的最小间隔，避免每秒刷屏 */
    private static final long WARN_INTERVAL_MS = 60_000L;
    /* MNS 单次批量拉取的条数上限 */
    private static final int MAX_BATCH_SIZE = 16;
    /* MNS 长轮询等待秒数上限 */
    private static final int MAX_WAIT_SECONDS = 30;

    private final AliProperties properties;

    private final IMediaService mediaService;

    private final IMediaStorage mediaStorage;

    // 原实现（Jackson）：private final ObjectMapper objectMapper = new ObjectMapper();

    /* MNS 队列引用，懒加载；未配置 MNS 时保持为 null */
    private volatile CloudQueue queue;

    /* MNS 客户端，用于关机时释放连接 */
    private volatile MNSClient client;

    /* 上次打印「MNS 不可用」告警的时间戳 */
    private volatile long lastWarnAt;

    /**
     * 长轮询消费点播事件通知。
     * <p>
     * 单次执行会阻塞最多 {@code tj.ali.mns.wait-seconds} 秒，因此调度线程池要有足够线程。
     * </p>
     */
    @Scheduled(fixedDelayString = "${tj.media.event.interval:1s}",
            initialDelayString = "${tj.media.event.initial-delay:30s}")
    public void consumeEventNotify() {
        AliProperties.MnsProperties mns = properties.getMns();
        if (mns == null || !mns.isEnabled()) {
            return;
        }
        CloudQueue mq = resolveQueue(mns);
        if (mq == null) {
            return;
        }
        // 1.长轮询批量拉取事件消息（参数做边界收敛，配错了也不会一直报错）
        int batchSize = Math.clamp(mns.getBatchSize(), 1, MAX_BATCH_SIZE);
        int waitSeconds = Math.clamp(mns.getWaitSeconds(), 1, MAX_WAIT_SECONDS);
        List<Message> messages;
        try {
            messages = mq.batchPopMessage(batchSize, waitSeconds);
        } catch (Exception e) {
            if (e instanceof ServiceException se && mq.isMessageNotExist(se)) {
                // 等待超时且队列无消息，属正常情况
                log.debug("MNS 队列暂无点播事件通知");
            } else {
                warnUnavailable("拉取 MNS 点播事件通知失败", e);
            }
            return;
        }
        if (CollUtils.isEmpty(messages)) {
            return;
        }
        // 2.逐条处理
        log.debug("拉取到 {} 条点播事件通知", messages.size());
        for (Message message : messages) {
            handleMessage(mq, message, mns);
        }
    }

    /**
     * 处理单条事件消息。
     */
    private void handleMessage(CloudQueue mq, Message message, AliProperties.MnsProperties mns) {
        try {
            // 1.解析事件类型与视频标识
            JSONObject node = JSON.parseObject(message.getMessageBodyAsRawString());
            String eventType = node.getString(FIELD_EVENT_TYPE);
            String videoId = node.getString(FIELD_VIDEO_ID);
            // 原实现（Jackson）：
            // JsonNode node = objectMapper.readTree(message.getMessageBodyAsRawString());
            // String eventType = node.path(FIELD_EVENT_TYPE).asText(null);
            // String videoId = node.path(FIELD_VIDEO_ID).asText(null);
            boolean interested = CollUtils.isNotEmpty(mns.getEventTypes())
                    && mns.getEventTypes().contains(eventType);
            if (StringUtils.isBlank(videoId) || !interested) {
                // 不关心的事件也要确认，否则消息会反复重投
                log.debug("忽略点播事件通知，EventType={}，VideoId={}", eventType, videoId);
                deleteMessage(mq, message);
                return;
            }
            // 2.回查点播，拿权威的媒资信息
            List<Media> mediaList = mediaStorage.queryMediaInfos(videoId);
            if (CollUtils.isEmpty(mediaList)) {
                log.warn("点播未返回媒资[{}]信息，跳过本次事件，EventType={}", videoId, eventType);
                deleteMessage(mq, message);
                return;
            }
            // 3.回写媒资信息（记录不存在则新增，存在则刷新状态/封面/播放地址）
            Media media = mediaList.getFirst();
            mediaService.updateMediaProcedureResult(media);
            log.info("点播事件[{}]处理完成，videoId={}，媒资状态同步为 {}",
                    eventType, videoId, media.getStatus());
            deleteMessage(mq, message);
        } catch (Exception e) {
            onFailure(mq, message, e);
        }
    }

    /**
     * 处理失败：超过重试上限的消息丢弃并告警，其余保留等 MNS 重新投递。
     */
    private void onFailure(CloudQueue mq, Message message, Exception e) {
        Integer dequeueCount = message.getDequeueCount();
        if (dequeueCount != null && dequeueCount > properties.getMns().getMaxRetry()) {
            log.error("点播事件通知已重投 {} 次仍失败，放弃处理。messageId={}，body={}",
                    dequeueCount, message.getMessageId(), readBody(message), e);
            deleteMessage(mq, message);
            return;
        }
        log.error("处理点播事件通知失败，等待 MNS 重新投递。messageId={}，body={}",
                message.getMessageId(), readBody(message), e);
    }

    /**
     * 获取 MNS 队列引用（懒加载，双检锁）。
     *
     * @return 队列引用；未配置 MNS 或初始化失败时返回 null
     */
    private CloudQueue resolveQueue(AliProperties.MnsProperties mns) {
        CloudQueue current = queue;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (queue != null) {
                return queue;
            }
            if (StringUtils.isBlank(mns.getEndpoint()) || StringUtils.isBlank(mns.getQueue())) {
                warnUnavailable("未配置 tj.ali.mns.endpoint / tj.ali.mns.queue，点播事件通知消费未启用", null);
                return null;
            }
            try {
                client = new CloudAccount(properties.getAccessId(), properties.getAccessKey(), mns.getEndpoint())
                        .getMNSClient();
                queue = client.getQueueRef(mns.getQueue());
                log.info("点播事件通知消费已启动，endpoint={}，queue={}", mns.getEndpoint(), mns.getQueue());
                return queue;
            } catch (Exception e) {
                warnUnavailable("初始化 MNS 客户端失败，稍后重试", e);
                closeClient();
                return null;
            }
        }
    }

    /**
     * 打印「MNS 不可用」告警，一分钟内只打一次，避免长轮询失败时刷屏。
     *
     * @param message 告警内容
     * @param e       异常，可为 null
     */
    private void warnUnavailable(String message, Exception e) {
        long now = System.currentTimeMillis();
        if (now - lastWarnAt < WARN_INTERVAL_MS) {
            return;
        }
        lastWarnAt = now;
        if (e == null) {
            log.warn(message);
        } else {
            log.error(message, e);
        }
    }

    /**
     * 删除（确认）消息，失败只告警：消息会被重新投递，不影响正确性。
     */
    private void deleteMessage(CloudQueue mq, Message message) {
        try {
            mq.deleteMessage(message.getReceiptHandle());
        } catch (Exception e) {
            log.warn("确认 MNS 消息失败，可能被重复投递。messageId={}", message.getMessageId(), e);
        }
    }

    /**
     * 读取消息体，仅用于日志，失败不影响主流程。
     */
    private String readBody(Message message) {
        try {
            return message.getMessageBodyAsRawString();
        } catch (Exception e) {
            return "<读取消息体失败>";
        }
    }

    /**
     * 释放 MNS 客户端连接。
     */
    @PreDestroy
    public void destroy() {
        closeClient();
    }

    private void closeClient() {
        MNSClient current = client;
        client = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception e) {
                log.warn("关闭 MNS 客户端失败", e);
            }
        }
    }
}
