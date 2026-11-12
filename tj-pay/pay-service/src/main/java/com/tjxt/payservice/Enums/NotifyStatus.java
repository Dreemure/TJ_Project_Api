package com.tjxt.payservice.Enums;

import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 业务端回调（通知）状态机。
 *
 * <p>迁移自老项目 {@code com.tianji.pay.constants.NotifyStatus}，数值与语义 1:1。
 * 放在 {@code Enums} 而不是 {@code Constants}：它是枚举、要参与 {@link BaseEnum}
 * 的「值 ↔ 描述」转换，与本项目 {@code Enums/UserStatus} 的落位方式一致。</p>
 *
 * <p><b>为什么数值不能动</b>：{@code pay_order.notify_status} 是 {@code tinyint}，
 * 存量数据按这套数值存储；且 {@code RefundOrder.notifyStatus} 的注释语义与此处不同
 * （见 {@code RefundOrder#notifyStatus} 的说明），迁移时只搬运、不重排。</p>
 */
@Getter
public enum NotifyStatus implements BaseEnum {

    /** 尚未开始回调业务端 */
    UN_CALL(0, "未开始回调"),
    /** 正在回调（乐观锁生效中，业务端还没确认） */
    CALLING(1, "回调进行中"),
    /** 业务端已确认收到 */
    SUCCESS(2, "回调成功"),
    /** 所有重试都失败，不再回调 */
    FAILED(3, "所有回调都已失败"),
    ;

    /** 落库用的数值 */
    private final int value;

    /** 中文描述，仅用于展示 */
    private final String desc;

    NotifyStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }
}
