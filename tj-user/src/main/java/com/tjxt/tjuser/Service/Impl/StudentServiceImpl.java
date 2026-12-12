package com.tjxt.tjuser.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.RandomUtils;
import com.tjxt.tjuser.Constants.UserConstants;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Model.Dto.StudentFormDTO;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.StudentPageVo;
import com.tjxt.tjuser.Service.IStudentService;
import com.tjxt.tjuser.Service.IUserDetailService;
import com.tjxt.tjuser.Service.IUserService;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * <p>
 * 学员详情表 服务实现类
 * </p>
 */
@Service
@RequiredArgsConstructor
public class StudentServiceImpl implements IStudentService {

    private final IUserService userService;
    private final IUserDetailService detailService;

    /** 交易服务 gRPC 客户端：统计学员已报名课程数量 */
    private final TradeGrpcClient tradeGrpcClient;

    /**
     * outbox 写入端：学员注册事件与学生账号、详情同事务落库，
     * 由 tj-common 的 OutboxRelay 异步发布，不在注册主链路里发 MQ。
     */
    private final OutboxWriter outboxWriter;

    @Override
    @Transactional
    public void saveStudent(StudentFormDTO studentFormDTO) {
        // 1.新增用户账号
        User user = new User();
        user.setCellPhone(studentFormDTO.getCellPhone());
        user.setPassword(studentFormDTO.getPassword());
        user.setType(UserType.STUDENT);
        userService.addUserByPhone(user, studentFormDTO.getCode());

        // 2.新增学员详情
        // 说明：user_detail 行是显式插入的，数据库没有触发器；type 字段故意不赋值，
        // 由表结构默认值（2 = 学生）决定，与老项目语义保持一致。
        // role_id 为 NOT NULL，因此这里必须显式给出学生角色id。
        UserDetail student = new UserDetail();
        student.setId(user.getId());
        student.setName(RandomUtils.randomString(8));
        student.setRoleId(UserConstants.STUDENT_ROLE_ID);
        detailService.save(student);

        // ===== outbox 接入：学员注册成功后追加注册事件 =====
        // 原逻辑未改动，只在 user + user_detail 都写完之后追加；append 抛错会让整个
        // @Transactional 注册事务回滚，避免"账号建了、事件丢了"；payload 不放手机号/密码。
        outboxWriter.append("user", String.valueOf(user.getId()), "user.registered",
                JSON.toJSONString(Map.of(
                        "userId", user.getId(),
                        "userType", UserType.STUDENT.getValue(),
                        "registeredAt", LocalDateTime.now().toString(),
                        "source", "student_register")));
    }

    @Override
    public void updateMyPassword(StudentFormDTO studentFormDTO) {
        userService.updatePasswordByPhone(
                studentFormDTO.getCellPhone(), studentFormDTO.getCode(), studentFormDTO.getPassword()
        );
    }

    @Override
    public PageDTO<StudentPageVo> queryStudentPage(UserPageQuery query) {
        // 1.分页条件
        Page<UserDetail> page = detailService.queryUserDetailByPage(query, UserType.STUDENT);
        List<UserDetail> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }

        // 2.查询购买的课程数量
        List<Long> stuIds = records.stream().map(UserDetail::getId).collect(Collectors.toList());
        // 调用失败时该方法降级返回空 Map，因此取不到值是正常的，这里不做断言
        Map<Long, Integer> numMap = tradeGrpcClient.countEnrollCourseOfStudent(stuIds);

        // 3.处理vo
        List<StudentPageVo> list = new ArrayList<>(records.size());
        for (UserDetail r : records) {
            StudentPageVo v = BeanUtils.toBean(r, StudentPageVo.class);
            list.add(v);
            v.setCourseAmount(numMap.get(r.getId()));
        }
        return new PageDTO<>(page.getTotal(), page.getPages(), list);
    }
}
