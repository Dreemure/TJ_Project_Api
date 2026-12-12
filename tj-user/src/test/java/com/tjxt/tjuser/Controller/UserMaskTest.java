package com.tjxt.tjuser.Controller;

import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 匿名查询的脱敏投影：只保留公开名片字段，联系方式与单位等一律置空。
 */
class UserMaskTest {

    @Test
    void maskKeepsPublicProfileOnly() {
        UserDTO user = new UserDTO();
        user.setId(1L);
        user.setName("张三");
        user.setIcon("icon");
        user.setIntro("简介");
        user.setType(2);
        user.setCellPhone("13800000000");
        user.setRoleId(2L);
        user.setJob("学生");
        user.setPhoto("photo");
        user.setUsername("zhangsan");
        user.setEmail("a@b.c");
        user.setQq("1");
        user.setProvince("浙江");
        user.setCity("杭州");
        user.setDistrict("西湖");
        user.setGender(1);

        UserController.maskUser(user);

        assertThat(user.getId()).isEqualTo(1L);
        assertThat(user.getName()).isEqualTo("张三");
        assertThat(user.getIcon()).isEqualTo("icon");
        assertThat(user.getIntro()).isEqualTo("简介");
        assertThat(user.getType()).isEqualTo(2);
        assertThat(user.getCellPhone()).isNull();
        assertThat(user.getRoleId()).isNull();
        assertThat(user.getJob()).isNull();
        assertThat(user.getPhoto()).isNull();
        assertThat(user.getUsername()).isNull();
        assertThat(user.getEmail()).isNull();
        assertThat(user.getQq()).isNull();
        assertThat(user.getProvince()).isNull();
        assertThat(user.getCity()).isNull();
        assertThat(user.getDistrict()).isNull();
        assertThat(user.getGender()).isNull();
    }
}
