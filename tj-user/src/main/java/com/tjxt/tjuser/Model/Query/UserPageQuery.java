package com.tjxt.tjuser.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用户（教师/学员/员工）分页查询条件。
 * <p>分页与排序字段（pageNo/pageSize/sortBy/isAsc）继承自
 * {@link PageQuery}，其中 {@code toMpPageDefaultSortByCreateTimeDesc()}
 * 提供"默认按注册时间倒序"的排序约定，Service 层直接调用即可。</p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "用户分页查询条件")
public class UserPageQuery extends PageQuery {

    @Schema(description = "账户状态：0-禁用，1-正常")
    private Integer status;

    @Schema(description = "用户名称（user_detail.name，模糊匹配）")
    private String name;

    @Schema(description = "手机号码（user.cell_phone，精确匹配）")
    private String phone;
}
