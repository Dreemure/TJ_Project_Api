package com.tjxt.tjuser.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjuser.Model.Dto.StudentFormDTO;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.StudentPageVo;
import com.tjxt.tjuser.Service.IStudentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 学员详情表 前端控制器
 * </p>
 * <p>
 * 提供学员（{@code UserType.STUDENT}）的注册、自助改密与分页查询。
 * </p>
 *
 * @author 虎哥
 * @since 2022-07-12
 */
@Tag(name = "学员管理接口", description = "学员管理相关接口")
@RestController
@RequestMapping("/v2/students")
@RequiredArgsConstructor
public class StudentController {

    private final IStudentService studentService;

    /**
     * 分页查询学生信息。
     *
     * @param pageQuery 分页查询条件（状态、姓名、手机号）
     * @return 学员分页结果
     */
    @Operation(summary = "分页查询学生信息")
    @GetMapping("/page")
    public PageDTO<StudentPageVo> queryStudentPage(UserPageQuery pageQuery) {
        return studentService.queryStudentPage(pageQuery);
    }

    /**
     * 学员注册。
     *
     * @param studentFormDTO 注册表单（手机号、密码、验证码）
     */
    @Operation(summary = "学员注册")
    @PostMapping("/register")
    public void registerStudent(@RequestBody StudentFormDTO studentFormDTO) {
        studentService.saveStudent(studentFormDTO);
    }

    /**
     * 修改学员密码。
     *
     * @param studentFormDTO 表单（手机号、新密码、验证码）
     */
    @Operation(summary = "修改学员密码")
    @PutMapping("/password")
    public void updateMyPassword(@RequestBody StudentFormDTO studentFormDTO) {
        studentService.updateMyPassword(studentFormDTO);
    }
}
