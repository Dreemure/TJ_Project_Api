package com.tjxt.tjuser;

import lombok.extern.slf4j.Slf4j;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 用户服务启动类。
 *
 * <p><b>为什么这里显式声明 {@code @MapperScan}</b>：tj-common 的 {@code MybatisPlusConfig}
 * 本身不做 Mapper 扫描，剩下的就靠 MyBatis-Plus 的自动扫描；而自动扫描的行为在不同版本下有两种
 * ——只扫带 {@code @Mapper} 的接口，或扫启动类包下**全部**接口。若是后者，
 * {@code Service} 层的 {@code IUserService}/{@code IUserDetailService}/{@code ICodeService} 等
 * 也会被注册成 Mapper 代理，与 {@code *ServiceImpl} 形成同类型双 Bean，启动直接失败。</p>
 *
 * <p>显式限定到 Mapper 包后，两种行为下都只有两个 Mapper 被注册（这与老项目的
 * {@code @MapperScan("com.tianji.user.mapper")} 一致），消除了这个不确定性。</p>
 */
@Slf4j
@MapperScan("com.tjxt.tjuser.Mapper")
@SpringBootApplication
public class UserApplication {

    public static void main(String[] args) {
        SpringApplication.run(UserApplication.class, args);
    }

}
