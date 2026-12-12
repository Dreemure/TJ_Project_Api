package com.tjxt.tjdata.Controller;

import com.tjxt.tjdata.Model.Dto.BoardDataSetDTO;
import com.tjxt.tjdata.Model.Vo.EchartsVO;
import com.tjxt.tjdata.Service.IBoardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 提供经营看板相关的 HTTP 接口。
 */
@RestController
@RequestMapping("/v2/data/board")
@Tag(name = "看板数据相关操作")
@Slf4j
public class BoardController {

    @Autowired
    private IBoardService boardService;

    /**
     * 看板数据获取。
     *
     * @param types 要匹配的业务类型集合
     * @return ECharts
     */
    @GetMapping
    @Operation(summary = "看板数据获取")
    public EchartsVO boardData(@RequestParam("types") List<Integer> types){
        return boardService.boardData(types);
    }

    /**
     * 看板数据设置。
     *
     * @param boardDataSetDTO 调用方传入的榜单数据set数据
     */
    @PreAuthorize("hasAuthority('data:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @PutMapping("set")
    @Operation(summary = "看板数据设置")
    public void setiBoardData(@Validated @RequestBody BoardDataSetDTO boardDataSetDTO){
        boardService.setBoardData(boardDataSetDTO);
    }
}
