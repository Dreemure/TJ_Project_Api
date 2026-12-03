package com.tjxt.payservice.Controller;

import com.tjxt.paydomain.Model.Dto.PayChannelDTO;
import com.tjxt.payservice.Service.IPayChannelService;
import com.tjxt.tjcommon.Utils.BeanUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 支付渠道 前端控制器
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.controller.PayChannelController}，
 * 路径加 {@code /v2} 前缀、注解换成 springdoc，方法集与老代码一致。</p>
 *
 * <p><b>为什么入参可以继续用 pay-domain 的 {@code PayChannelDTO}</b>：它是 {@code @Data}
 * （隐式无参构造 + setter），反序列化稳定；而且老项目就是"同一个 DTO 既当返回对象、
 * 又当新增/修改表单"，改成分离的两个类会与老接口的字段/校验不一致，
 * 因此保持 1:1（{@code @Valid} 触发的 {@code @NotNull/@Pattern} 校验也照旧生效）。</p>
 */
@Tag(name = "支付相关接口")
@RestController
@RequiredArgsConstructor
@RequestMapping("/v2/pay-channels")
public class PayChannelController {

    private final IPayChannelService channelService;

    /**
     * 查询全部支付渠道。
     * <p>返回 DTO 而不是实体：实体带审计字段（creater/updater），不应外泄。</p>
     * @return 支付渠道列表
     */
    @Operation(summary = "查询支付渠道列表")
    @GetMapping("/list")
    public List<PayChannelDTO> listAllPayChannels() {
        return BeanUtils.copyList(channelService.list(), PayChannelDTO.class);
    }

    /**
     * 新增支付渠道。
     * @param channelDTO 调用方传入的支付渠道数据
     * @return 查询得到或新生成的标识
     */
    @Operation(summary = "添加支付渠道")
    @PostMapping
    public Long addPayChannel(@Valid @RequestBody PayChannelDTO channelDTO) {
        return channelService.addPayChannel(channelDTO);
    }

    /**
     * 修改支付渠道。
     * <p>路径上的 id 覆盖请求体里的 id（与老代码一致），避免"改 A 却传了 B 的 id"。</p>
     * @param id 支付渠道id
     * @param channelDTO 调用方传入的支付渠道数据
     */
    @Operation(summary = "修改支付渠道")
    @PutMapping("/{id}")
    public void updatePayChannel(
            @Parameter(description = "支付渠道id", example = "1") @PathVariable("id") Long id,
            @RequestBody PayChannelDTO channelDTO) {
        channelDTO.setId(id);
        channelService.updatePayChannel(channelDTO);
    }
}
