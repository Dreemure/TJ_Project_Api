package com.tjxt.tjuser.Config;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Enums.UserStatus;
import com.tjxt.tjuser.Mapper.UserDetailMapper;
import com.tjxt.tjuser.Mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import static com.tjxt.tjuser.Constants.UserConstants.DEFAULT_PASSWORD;
import static com.tjxt.tjuser.Constants.UserConstants.STUDENT_ROLE_ID;

/** 为学习环境创建原种子数据对应的演示学员。 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "tj.user.demo-student.enabled", havingValue = "true")
public class DemoStudentInitializer implements ApplicationRunner {

    private static final long DEMO_ID = 2L;
    private static final String USERNAME = "jack";
    private static final String PHONE = "13500010003";

    private final UserMapper users;
    private final UserDetailMapper details;
    private final PasswordEncoder passwordEncoder;
    private final SensitiveFieldCrypto fieldCrypto;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.exists(Wrappers.lambdaQuery(User.class).eq(User::getType, UserType.STUDENT))
                || users.selectById(DEMO_ID) != null || details.selectById(DEMO_ID) != null) {
            return;
        }

        try {
            users.insert(new User()
                    .setId(DEMO_ID)
                    .setUsername(USERNAME)
                    .setCellPhone(PHONE)
                    .setCellPhoneHash(fieldCrypto.blindIndex(PHONE))
                    .setPassword(passwordEncoder.encode(DEFAULT_PASSWORD))
                    .setType(UserType.STUDENT)
                    .setStatus(UserStatus.NORMAL));
        } catch (DuplicateKeyException collision) {
            // 并发初始化或账号标识冲突时，交由现有账号处理。
            return;
        }

        details.insert(new UserDetail()
                .setId(DEMO_ID)
                .setType(UserType.STUDENT)
                .setName("演示学员")
                .setRoleId(STUDENT_ROLE_ID));
    }
}
