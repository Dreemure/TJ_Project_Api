package com.tjxt.tjuser.Service.Impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.TeacherPageVO;
import com.tjxt.tjuser.Service.ITeacherService;
import com.tjxt.tjuser.Service.IUserDetailService;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.SubNumAndCourseNumDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * <p>
 * 教师详情表 服务实现类
 * </p>
 */
@Service
@RequiredArgsConstructor
public class TeacherServiceImpl implements ITeacherService {

    private final IUserDetailService detailService;

    /** 课程服务 gRPC 客户端：查询老师负责的课程数、出题数 */
    private final CourseGrpcClient courseGrpcClient;

    @Override
    public PageDTO<TeacherPageVO> queryTeacherPage(UserPageQuery pageQuery) {
        // 1.分页参数
        Page<UserDetail> page = detailService.queryUserDetailByPage(pageQuery, UserType.TEACHER);
        // 2.处理返回值
        List<UserDetail> records = page.getRecords();
        // 2.1.查询老师的试题数量、课程数量
        List<Long> ids = records.stream().map(UserDetail::getId).collect(Collectors.toList());
        List<SubNumAndCourseNumDTO> countDTOs = courseGrpcClient.infoByTeacherIds(ids);
        Map<Long, SubNumAndCourseNumDTO> map = countDTOs.stream()
                .collect(Collectors.toMap(SubNumAndCourseNumDTO::getTeacherId, s -> s));
        // 2.2.数据转换
        List<TeacherPageVO> list = new ArrayList<>(records.size());
        for (UserDetail record : records) {
            TeacherPageVO teacherPageVO = BeanUtils.toBean(record, TeacherPageVO.class);
            SubNumAndCourseNumDTO sc = map.get(teacherPageVO.getId());
            // 课程服务只返回"有统计数据的老师"：新老师还没有课程/题目时 map 里没有这一项，
            // 课程服务不可用时也会返回空集合 —— 两种都要用 0 兜底，否则老师列表整体 500
            //（老代码这里是裸的 sc.getXxx()，属于真 bug，移植时修掉）
            teacherPageVO.setCourseAmount(sc == null || sc.getCourseNum() == null ? 0 : sc.getCourseNum());
            teacherPageVO.setExamQuestionAmount(sc == null || sc.getSubjectNum() == null ? 0 : sc.getSubjectNum());
            list.add(teacherPageVO);
        }
        return new PageDTO<>(page.getTotal(), page.getPages(), list);
    }
}
