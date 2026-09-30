package com.tjxt.tjdata.Controller;

import com.tjxt.tjdata.Model.Dto.BoardDataSetDTO;
import com.tjxt.tjdata.Model.Vo.EchartsVO;
import com.tjxt.tjdata.Service.IBoardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/data/board")
@Tag(name = "看板数据相关操作")
@Slf4j
public class BoardController {

    @Autowired
    private IBoardService boardService;

    @GetMapping
    @Operation(description = "看板数据获取")
    public EchartsVO boardData(@RequestParam("types") List<Integer> types){
        return boardService.boardData(types);
    }

    @PutMapping("set")
    @Operation(description = "看板数据设置")
    public void setiBoardData(@Validated @RequestBody BoardDataSetDTO boardDataSetDTO){
        boardService.setBoardData(boardDataSetDTO);
    }
}
