package com.tjxt.tjcommon.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 承载业务对象的 ID 和名称。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "id和name键值对")
public class IdNameDTO {

    @Schema(description = "id")
    private Long id;

    @Schema(description = "name")
    private String name;
}
