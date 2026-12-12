package com.tjxt.tjdata.Controller;

import com.tjxt.tjdata.Model.Dto.Top10DataSetDTO;
import com.tjxt.tjdata.Model.Vo.Top10DataVO;
import com.tjxt.tjdata.Service.ITop10Service;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * 提供实时前十排行相关的 HTTP 接口。
 */
@RestController
@RequestMapping("/v2/data/top10")
@Tag(name = "工作台top10数据相关接口")
public class Top10Controller {

    @Autowired
    private ITop10Service top10Service;

    /**
     * 查询看板的实时前十排行。
     *
     * @return 前十数据
     */
    @GetMapping
    @Operation(summary = "top10数据获取")
    public Top10DataVO getTop10Data() {
        return top10Service.getTop10Data();
    }

    /**
     * 保存看板的实时前十排行数据。
     *
     * @param top10DataSetDTO 调用方传入的前十数据set数据
     */
    @PreAuthorize("hasAuthority('data:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PutMapping("set")
    @Operation(summary = "设置top10数据")
    public void setTop10Data(@RequestBody @Validated Top10DataSetDTO top10DataSetDTO) {
        top10Service.setTop10Data(top10DataSetDTO);
    }

}
