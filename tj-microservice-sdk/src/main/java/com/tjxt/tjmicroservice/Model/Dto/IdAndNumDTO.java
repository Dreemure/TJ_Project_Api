package com.tjxt.tjmicroservice.Model.Dto;

import com.tjxt.tjcommon.Utils.CollUtils;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * id和nun模型，一个id对应的数量可以用与查询id和num的关系
 * @since 2026/09/06 13:20
 * @version 1.0.0
 **/
@Data
@AllArgsConstructor
@NoArgsConstructor
public class IdAndNumDTO {
    private Long id;
    private Integer num;
    /**
     * 处理tomap。
     *
     * @param list 待转换的记录列表
     * @return 本次操作汇总得到的键值结果
     */
    public static Map<Long, Integer> toMap(List<IdAndNumDTO> list){
        if (CollUtils.isEmpty(list)) {
            return CollUtils.emptyMap();
        }
        return list.stream().collect(Collectors.toMap(IdAndNumDTO::getId, IdAndNumDTO::getNum));
    }
}
