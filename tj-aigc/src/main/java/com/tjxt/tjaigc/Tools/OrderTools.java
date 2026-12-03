package com.tjxt.tjaigc.Tools;

import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 供模型调用的预下单工具，复用交易服务的确认逻辑。
 */
@Component
@RequiredArgsConstructor
public class OrderTools {
    private final TradeGrpcClient tradeClient;

    /**
     * 只获取确认信息，实际下单仍由用户在页面完成。
     * @param courseIds 课程ID集合
     * @return JSONobject
     */
    public JSONObject prePlaceOrder(List<Long> courseIds) {
        if (courseIds == null || courseIds.isEmpty() || courseIds.size() > 10) {
            throw new BadRequestException("请选择 1 至 10 门课程");
        }
        return tradeClient.prePlaceOrder(courseIds.stream().distinct().toList());
    }
}
