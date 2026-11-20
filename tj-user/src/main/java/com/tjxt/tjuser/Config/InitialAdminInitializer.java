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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import static com.tjxt.tjcommon.Constants.RegexConstants.PHONE_PATTERN;
import static com.tjxt.tjuser.Constants.UserConstants.DEMO_ADMIN_PASSWORD;
import static com.tjxt.tjuser.Constants.UserConstants.INITIAL_ADMIN_ID;

/** 使用部署提供的凭据创建首个管理员，本地学习环境可显式启用演示凭据。 */
@Component
@RequiredArgsConstructor
public class InitialAdminInitializer implements ApplicationRunner {

    private static final long ADMIN_ROLE_ID = 1L;
    private static final String USERNAME = "admin";
    private static final String DEMO_PHONE = "13500010002";

    private final UserMapper users;
    private final UserDetailMapper details;
    private final PasswordEncoder passwordEncoder;
    private final SensitiveFieldCrypto fieldCrypto;

    @Value("${tj.user.demo-admin.enabled:false}")
    private boolean demoEnabled;

    @Value("${tj.user.bootstrap-admin.phone:}")
    private String bootstrapPhone;

    @Value("${tj.user.bootstrap-admin.password:}")
    private String bootstrapPassword;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!demoEnabled && bootstrapPhone.isBlank() && bootstrapPassword.isBlank()) {
            return;
        }
        if (users.exists(Wrappers.lambdaQuery(User.class).eq(User::getType, UserType.STAFF))
                || users.selectById(INITIAL_ADMIN_ID) != null || details.selectById(INITIAL_ADMIN_ID) != null) {
            return;
        }

        String phone = demoEnabled ? DEMO_PHONE : bootstrapPhone;
        String password = demoEnabled ? DEMO_ADMIN_PASSWORD : bootstrapPassword;
        if (!demoEnabled && (!phone.matches(PHONE_PATTERN) || password.isBlank() || password.length() < 16)) {
            throw new IllegalStateException("管理员初始化需要有效手机号和至少 16 字符的密码");
        }

        try {
            users.insert(new User()
                    .setId(INITIAL_ADMIN_ID)
                    .setUsername(USERNAME)
                    .setCellPhone(phone)
                    .setCellPhoneHash(fieldCrypto.blindIndex(phone))
                    .setPassword(passwordEncoder.encode(password))
                    .setType(UserType.STAFF)
                    .setStatus(UserStatus.NORMAL));
        } catch (DuplicateKeyException collision) {
            // 滚动启动并发或现有身份占用用户名时，保留已有账号。
            return;
        }

        details.insert(new UserDetail()
                .setId(INITIAL_ADMIN_ID)
                .setType(UserType.STAFF)
                .setName(demoEnabled ? "演示管理员" : "管理员")
                .setRoleId(ADMIN_ROLE_ID));
    }
}
