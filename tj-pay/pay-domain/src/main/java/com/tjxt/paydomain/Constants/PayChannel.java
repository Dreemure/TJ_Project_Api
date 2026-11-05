package com.tjxt.paydomain.Constants;

import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.Getter;

/**
 * 支付渠道编码，枚举名 wxPay、aliPay 是落库及跨服务协议的一部分，不能随意改名。
 * <p>渠道展示名通过 desc 获取，未知渠道码原样返回。
 */
@Getter
public enum PayChannel {
    wxPay("微信支付"),
    aliPay("支付宝支付"),
    ;

    /**
     * 渠道中文描述，仅用于展示/日志。
     */
    private final String desc;

    PayChannel(String desc) {
        this.desc = desc;
    }

    /**
     * 返回渠道展示名；空值返回空串，未知编码原样返回，避免历史数据导致列表查询失败。
     *
     * @param value 渠道编码（枚举名，例如 aliPay）
     * @return 渠道中文描述；value 为空白时返回空串；value 非空但枚举不认识时原样返回 value
     */
    public static String desc(String value) {
        if (StringUtils.isBlank(value)) {
            return "";
        }
        try {
            return PayChannel.valueOf(value).getDesc();
        } catch (IllegalArgumentException e) {
            // 未知渠道码：兜底为原样返回（不是"未知"），便于从页面上直接看出库里存的是什么
            return value;
        }
    }
}
