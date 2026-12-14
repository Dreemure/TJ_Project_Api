package com.tjxt.tjcourse.Controller;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjcommon.Validate.Annotations.ParamChecker;
import com.tjxt.tjcourse.Model.Dto.*;
import com.tjxt.tjcourse.Model.Vo.*;
import com.tjxt.tjcourse.Service.*;
import com.tjxt.tjcourse.Utils.CourseAccessGuard;
import com.tjxt.tjcourse.Utils.CourseSaveBaseGroup;
import com.tjxt.tjcourse.Utils.CourseViewCounter;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 课程controller
 **/
@Tag(name = "课程相关接口", description = "课程相关接口")
@RestController
@RequestMapping("/v2/courses")
@Slf4j
@Validated
public class CourseController {

    @Autowired
    private CourseDraftQueryService courseDraftQueryService;

    @Autowired
    private CourseDraftCommandService courseDraftCommandService;

    @Autowired
    private ICourseCatalogueDraftService courseCatalogueDraftService;

    @Autowired
    private ICourseTeacherDraftService courseTeacherDraftService;

    @Autowired
    private ICourseService courseService;

    @Autowired
    private CourseCommandService courseCommandService;

    @Autowired
    private CourseQueryService courseQueryService;

    @Autowired
    private ICourseCatalogueService courseCatalogueService;

    @Autowired
    private CourseViewCounter courseViewCounter;

    @Autowired
    private CourseAccessGuard courseAccessGuard;

    /**
     * 获取课程基础信息。
     *
     * @param id 课程id
     * @param see 是否查看页面，默认是查看
     * @return 课程基础信息
     */
    @GetMapping("baseInfo/{id}")
    @Operation(summary = "获取课程基础信息", description = "是否是用于查看页面查看数据，默认是查看，如果不是界面查看数据就是编辑页面使用")
    public CourseBaseInfoVO baseInfo(
            @Parameter(description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id,
            @Parameter(description = "是否查看页面，默认是查看", required = false)
            @RequestParam(value = "see", required = false, defaultValue = "1") Boolean see) {
        if (!Boolean.TRUE.equals(see)) {
            courseAccessGuard.requireManage(id);
        }
        return courseDraftQueryService.getCourseBaseInfo(id, see);
    }

    /**
     * 保存课程基本信息。
     *
     * @param courseBaseInfoSaveDTO 调用方传入的课程基础信息save数据
     * @return 课程save
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("baseInfo/save")
    @Operation(summary = "保存课程基本信息")
    @ParamChecker
    // 校验非业务限制的字段
    public CourseSaveVO save(
            @RequestBody @Validated(CourseSaveBaseGroup.class) CourseBaseInfoSaveDTO courseBaseInfoSaveDTO) {
        courseAccessGuard.requireManageIfUpdate(courseBaseInfoSaveDTO.getId());
        return courseDraftCommandService.save(courseBaseInfoSaveDTO);
    }

    /**
     * 查询课程当前草稿版本。
     *
     * @param id 课程 ID
     * @return 保存草稿时用于版本校验的当前版本号
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @GetMapping("draftVersion/{id}")
    @Operation(summary = "读取课程草稿版本")
    public Integer draftVersion(@PathVariable("id") Long id) {
        courseAccessGuard.requireManage(id);
        return courseDraftQueryService.getDraftVersion(id);
    }

    /**
     * 获取课程的章节。
     *
     * @param id 课程id
     * @param see 是否查看页面，默认是查看
     * @param withPractice 是否包含练习，默认包含
     * @return 目录列表
     */
    @GetMapping("catas/{id}")
    @Operation(summary = "获取课程的章节")
    public List<CataVO> catas(
            @Parameter(description = "课程id", required = false, in = ParameterIn.PATH)
            @PathVariable(value = "id", required = false) Long id,
            @Parameter(description = "是否查看页面，默认是查看", required = false)
            @RequestParam(value = "see", required = false, defaultValue = "1") Boolean see,
            @Parameter(description = "是否包含练习，默认包含", required = false)
            @RequestParam(value = "withPractice", required = false, defaultValue = "1") Boolean withPractice) {
        if (!Boolean.TRUE.equals(see)) {
            courseAccessGuard.requireManage(id);
        }
        return courseCatalogueDraftService.queryCourseCatalogues(id, see, withPractice);
    }

    /**
     * 保存章节。
     *
     * @param cataSaveDTOS 传入的目录savedtos
     * @param id 课程id
     * @param step 步骤
     * @param version 调用方持有的版本号
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("catas/save/{id}/{step}")
    @Operation(summary = "保存章节")
    @ParamChecker
    public void catasSave(
            @RequestBody @Validated List<CataSaveDTO> cataSaveDTOS,
            @Parameter(description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id,
            @Parameter(description = "步骤", in = ParameterIn.PATH)
            @PathVariable("step") Integer step,
            @RequestParam("version") Integer version) {
        courseAccessGuard.requireManage(id);
        courseCatalogueDraftService.save(id, cataSaveDTOS, step, version);
    }

    /**
     * 课程视频。
     *
     * @param id 课程id
     * @param courseMediaDTOS 传入的课程媒资dtos
     * @param version 调用方持有的版本号
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("media/save/{id}")
    @Operation(summary = "课程视频")
    public void mediaSave(
            @Parameter(description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id,
            @RequestBody @Valid List<CourseMediaDTO> courseMediaDTOS,
            @RequestParam("version") Integer version) {
        courseAccessGuard.requireManage(id);
        courseCatalogueDraftService.saveMediaInfo(id, courseMediaDTOS, version);
    }

    /**
     * 保存草稿目录中的练习题。
     *
     * @param id 小节或练习id
     * @param cataSubjectDTO 传入的目录题目数据
     * @param version 调用方持有的版本号
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("subjects/save/{id}")
    @Operation(summary = "保存小节或练习中的题目")
    public void saveSuject(
            @Parameter(description = "小节或练习id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id,
            @RequestBody @Validated List<CataSubjectDTO> cataSubjectDTO,
            @RequestParam("version") Integer version) {
        courseAccessGuard.requireManageByCataId(id);
        courseCatalogueDraftService.saveSuject(id, cataSubjectDTO, version);
    }

    /**
     * 保存草稿课程的题目配置。
     *
     * @param id 课程 ID
     * @param version 调用方持有的版本号
     * @param topics 调用方传入的课程topicssave数据
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("topics/save/{id}")
    @Operation(summary = "一次保存课程目录和题目绑定")
    public void saveTopics(@PathVariable("id") Long id,
                           @RequestParam("version") Integer version,
                           @RequestBody @Valid CourseTopicsSaveDTO topics) {
        courseAccessGuard.requireManage(id);
        courseCatalogueDraftService.saveTopics(id, topics, version);
    }

    /**
     * 读取课程目录关联的练习题。
     *
     * @param id 小节或练习id
     * @return 目录简要题目列表
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @GetMapping("subjects/get/{id}")
    @Operation(summary = "获取小节或练习中的题目（用于编辑）")
    public List<CataSimpleSubjectVO> getSuject(
            @Parameter(description = "小节或练习id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id) {
        courseAccessGuard.requireManageByCataId(id);
        return courseCatalogueDraftService.getSuject(id);
    }

    /**
     * 查询课程相关的老师信息。
     *
     * @param id 课程id
     * @param see 是否查看页面，默认是查看
     * @return 课程教师列表
     */
    @GetMapping("teachers/{id}")
    @Operation(summary = "查询课程相关的老师信息")
    public List<CourseTeacherVO> teacher(
            @Parameter(description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id,
            @Parameter(description = "是否查看页面，默认是查看", required = false)
            @RequestParam(value = "see", required = false, defaultValue = "1") Boolean see) {
        if (!Boolean.TRUE.equals(see)) {
            courseAccessGuard.requireManage(id);
        }
        return courseTeacherDraftService.queryTeacherOfCourse(id, see);
    }

    /**
     * 保存草稿课程的教师关联。
     *
     * @param courseTeacherSaveDTO 调用方传入的课程教师save数据
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("teachers/save")
    @Operation(summary = "保存老师信息")
    public void teachersSave(
            @RequestBody @Validated CourseTeacherSaveDTO courseTeacherSaveDTO) {
        courseAccessGuard.requireManage(courseTeacherSaveDTO.getId());
        courseTeacherDraftService.save(courseTeacherSaveDTO);
    }

    /**
     * 课程上架。
     *
     * @param courseIdDTO 调用方传入的课程 ID数据
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("upShelf")
    @Operation(summary = "课程上架")
    public void upShelf(
            @RequestBody @Validated CourseIdDTO courseIdDTO) {
        courseAccessGuard.requireManage(courseIdDTO.getId());
        courseDraftCommandService.upShelf(courseIdDTO.getId(), courseIdDTO.getVersion());
    }

    /**
     * 在上架前检查课程草稿是否满足发布条件。
     *
     * @param id 课程id
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @GetMapping("checkBeforeUpShelf/{id}")
    @Operation(summary = "课程上架前校验")
    public void checkBeforeUpShelf(
            @Parameter(description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id) {
        courseAccessGuard.requireManage(id);
        courseDraftQueryService.checkBeforeUpShelf(id);
    }

    /**
     * 课程下架。
     *
     * @param courseIdDTO 调用方传入的课程 ID数据
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @PostMapping("downShelf")
    @Operation(summary = "课程下架")
    public void downShelf(
            @RequestBody @Validated CourseIdDTO courseIdDTO) {
        courseAccessGuard.requireManage(courseIdDTO.getId());
        courseDraftCommandService.downShelf(courseIdDTO.getId(), courseIdDTO.getVersion());
    }

    /**
     * 删除课程草稿。
     *
     * @param id 课程 ID
     * @param version 调用方持有的版本号
     */
    @PreAuthorize("hasAuthority('course:manage')")
    @DeleteMapping("delete/{id}")
    @Operation(summary = "删除课程草稿")
    public void deleteById(@PathVariable("id") Long id, @RequestParam("version") Integer version) {
        courseAccessGuard.requireManage(id);
        courseCommandService.delete(id, version);
    }

    /**
     * 根根条件列表获取课程信息。
     *
     * @param courseSimpleInfoListDTO 调用方传入的课程简要信息列表数据
     * @return 课程简要信息列表
     */
    @Operation(summary = "根根条件列表获取课程信息")
    @GetMapping("/simpleInfo/list")
    public List<CourseSimpleInfoDTO> getSimpleInfoList(CourseSimpleInfoListDTO courseSimpleInfoListDTO) {
        return courseService.getSimpleInfoList(courseSimpleInfoListDTO);
    }

    /**
     * 读取课程的目录索引列表。
     *
     * @param id 课程id
     * @return 目录简要信息列表
     */
    @Operation(summary = "根据课程id，查询所有章节的序号")
    @GetMapping("/catas/index/list/{id}")
    public List<CataSimpleInfoVO> catasIndexList(
            @Parameter(description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long id) {
        return courseCatalogueService.getCatasIndexList(id);
    }

    /**
     * 生成新增课程目录时可使用的 ID。
     *
     * @return 课程目录 ID
     */
    @Operation(summary = "生成练习id")
    @GetMapping("generator")
    public CourseCataIdVO generator() {
        return new CourseCataIdVO(IdWorker.getId());
    }

    /**
     * 管理端课程搜索接口。
     *
     * @param coursePageQuery 传入的课程分页查询
     * @return 课程分页结果
     */
    @PreAuthorize("hasAuthority('course:view')")
    @Operation(summary = "管理端课程搜索接口")
    @GetMapping("/page")
    public PageDTO<CoursePageVO> queryForPage(CoursePageQuery coursePageQuery) {
        return courseQueryService.queryPage(coursePageQuery);
    }

    /**
     * 管理端课程各状态数量汇总（顶部统计卡片）。
     *
     * @return 课程各状态数量统计
     */
    @PreAuthorize("hasAuthority('course:view')")
    @Operation(summary = "管理端课程状态统计")
    @GetMapping("/stats")
    public CourseStatsVO queryStats() {
        return courseQueryService.queryStats();
    }

    /**
     * 校验课程名称是否已经存在。
     *
     * @param id 课程id
     * @param name 课程名称
     * @return 名称exist
     */
    @Operation(summary = "校验课程名称是否已经存在")
    @GetMapping("/checkName")
    public NameExistVO checkNameExist(
            @Parameter(description = "课程id", required = false)
            @RequestParam(value = "id", required = false) Long id,
            @Parameter(description = "课程名称", required = true)
            @RequestParam(value = "name") String name) {
        return courseQueryService.checkName(name, id);
    }

    /**
     * 查询课程基本信息、目录、学习进度。
     *
     * @param courseId 课程id
     * @return 课程与小节
     */
    @Operation(summary = "查询课程基本信息、目录、学习进度")
    @GetMapping("/{id}/catalogs")
    public CourseAndSectionVO queryCourseAndCatalogById(
            @Parameter(name = "id", description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long courseId) {
        return courseService.queryCourseAndCatalogById(courseId);
    }

    /**
     * 记录一次公开课程详情浏览。
     *
     * <p>只由用户端详情页调用，管理端课程编辑/查看接口不计入浏览量。</p>
     *
     * @param courseId 课程 id
     * @return 当前 Redis 活跃批次的累计浏览量；课程总数由定时任务写入 MySQL
     */
    @PostMapping("/{id}/views")
    @Operation(summary = "记录课程浏览量")
    public Long recordCourseView(
            @Parameter(description = "课程id", required = true, in = ParameterIn.PATH)
            @PathVariable("id") Long courseId) {
        // 先走已有缓存和布隆过滤器校验，非法课程不会产生计数。
        courseService.getInfoById(courseId, false, false);
        return courseViewCounter.increment(courseId, UserContext.getUser());
    }
}
