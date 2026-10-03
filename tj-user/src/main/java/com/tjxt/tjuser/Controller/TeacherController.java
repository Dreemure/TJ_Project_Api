package com.tjxt.tjuser.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.TeacherPageVO;
import com.tjxt.tjuser.Service.ITeacherService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 * 教师详情表 前端控制器
 * </p>
 * <p>
 * 只提供教师（{@code UserType.TEACHER}）维度的分页查询，用户的增删改走 UserController。
 * </p>
 *
 * @author 虎哥
 * @since 2022-07-12
 */
@Tag(name = "教师管理接口", description = "教师管理相关接口")
@RestController
@RequestMapping("/v2/teachers")
@RequiredArgsConstructor
public class TeacherController {

    private final ITeacherService teacherService;

    /**
     * 分页查询教师信息。
     *
     * @param pageQuery 分页查询条件（状态、姓名、手机号）
     * @return 教师分页结果
     */
    @Operation(summary = "分页查询教师信息")
    @GetMapping("/page")
    public PageDTO<TeacherPageVO> queryTeacherPage(UserPageQuery pageQuery) {
        return teacherService.queryTeacherPage(pageQuery);
    }
}
