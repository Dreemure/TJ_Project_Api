package com.tjxt.tjmicroservice.Client;

import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithPhoneRequest;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithPhoneResponse;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithWxOpenidRequest;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithWxOpenidResponse;
import com.tjxt.tjmicroservice.proto.BindWxOpenidRequest;
import com.tjxt.tjmicroservice.proto.QueryUserByIdRequest;
import com.tjxt.tjmicroservice.proto.QueryUserByIdsRequest;
import com.tjxt.tjmicroservice.proto.QueryUserDetailRequest;
import com.tjxt.tjmicroservice.proto.QueryUserTypeRequest;
import com.tjxt.tjmicroservice.proto.UserServiceGrpc;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.Collections;
import java.util.List;


/**
 * 用户服务 gRPC 客户端封装。
 * 职责：通过 Spring Boot gRPC Starter 注入 Stub，调用 UserService，
 *       将 proto 对象转换为业务 DTO，并内聚降级逻辑（失败返回默认值）。
 */
@Slf4j
@RequiredArgsConstructor
public class UserGrpcClient {

    /**
     * 自动注入 Stub。
     * 对应 application.yml 中 spring.grpc.client.channels.* 的通道配置。
     */
    private final UserServiceGrpc.UserServiceBlockingV2Stub stub;

    // ==================== 业务方法 ====================

    /**
     * 根据手机号查询用户id。
     * <p>调用失败时降级返回 null。
     *
     * @param phone 手机号
     * @return 用户id；异常时返回 null
     */
    public Long exchangeUserIdWithPhone(String phone) {
        try {
            var request = ExchangeUserIdWithPhoneRequest.newBuilder()
                    .setPhone(phone)
                    .build();
            ExchangeUserIdWithPhoneResponse response = stub.exchangeUserIdWithPhone(request);
            return response.getUserId();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询用户服务异常：exchangeUserIdWithPhone, phone={}", phone, e);
            return null;
        }
    }

    /**
     * 根据微信 openid 查询用户id，查不到或调用失败时返回 null。
     *
     * @param openid 微信OpenID
     * @return 查询得到或新生成的标识
     */
    public Long exchangeUserIdWithWxOpenid(String openid) {
        try {
            ExchangeUserIdWithWxOpenidResponse response = stub.exchangeUserIdWithWxOpenid(
                    ExchangeUserIdWithWxOpenidRequest.newBuilder().setOpenid(openid).build());
            return response.getUserId() == 0L ? null : response.getUserId();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询用户服务异常：exchangeUserIdWithWxOpenid", e);
            return null;
        }
    }

    /**
     * 将微信 openid 绑定到学生账号，失败时抛出 RPC 异常给调用方处理。
     *
     * @param userId 用户ID
     * @param openid 微信OpenID
     * @param unionid 微信UnionID
     */
    public void bindWxOpenid(Long userId, String openid, String unionid) {
        try {
            stub.bindWxOpenid(BindWxOpenidRequest.newBuilder()
                    .setUserId(userId == null ? 0L : userId)
                    .setOpenid(openid == null ? "" : openid)
                    .setUnionid(unionid == null ? "" : unionid)
                    .build());
        } catch (StatusException e) {
            log.error("绑定微信 openid 失败：userId={}", userId, e);
            // BlockingV2Stub 的 RPC 方法声明抛出受检 StatusException。
            // 客户端封装对外保持运行时异常契约，避免调用方被迫修改方法签名。
            throw new StatusRuntimeException(e.getStatus(), e.getTrailers());
        } catch (StatusRuntimeException e) {
            log.error("绑定微信 openid 失败：userId={}", userId, e);
            throw e;
        }
    }

    /**
     * 登录接口。
     * <p>调用失败时降级返回 null。
     *
     * @param loginDTO 登录表单
     * @param isStaff  是否是员工
     * @return 登录用户信息；异常时返回 null
     */
    public LoginUserDTO queryUserDetail(LoginFormDTO loginDTO, boolean isStaff) {
        try {
            var request = QueryUserDetailRequest.newBuilder()
                    .setLoginDTO(convertToProtoLoginForm(loginDTO))
                    .setIsStaff(isStaff)
                    .build();
            var protoResponse = stub.queryUserDetail(request);
            return convertToBizLoginUser(protoResponse);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询用户服务异常：queryUserDetail, isStaff={}", isStaff, e);
            return null;
        }
    }

    /**
     * 查询用户类型。
     * <p>调用失败时降级返回 null。
     *
     * @param id 用户id
     * @return 用户类型（0-普通学员，1-老师，2-其他员工）；异常时返回 null
     */
    public Integer queryUserType(Long id) {
        try {
            var request = QueryUserTypeRequest.newBuilder()
                    .setId(id)
                    .build();
            return stub.queryUserType(request).getType();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询用户服务异常：queryUserType, id={}", id, e);
            return null;
        }
    }

    /**
     * 根据id批量查询用户信息。
     * <p>调用失败时降级返回空列表。
     *
     * @param ids 用户id集合
     * @return 用户列表；异常时返回空列表
     */
    public List<UserDTO> queryUserByIds(Iterable<Long> ids) {
        try {
            var builder = QueryUserByIdsRequest.newBuilder();
            if (ids != null) {
                builder.addAllIds(ids);
            }
            var response = stub.queryUserByIds(builder.build());
            return response.getUsersList().stream()
                    .map(this::convertToBizUser)
                    .toList();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询用户服务异常：queryUserByIds, ids={}", ids, e);
            return Collections.emptyList();
        }
    }

    /**
     * 根据id查询单个用户信息。
     * <p>调用失败时降级返回 null。
     *
     * @param id 用户id
     * @return 用户信息；异常时返回 null
     */
    public UserDTO queryUserById(Long id) {
        try {
            var request = QueryUserByIdRequest.newBuilder()
                    .setId(id)
                    .build();
            var protoResponse = stub.queryUserById(request);
            return convertToBizUser(protoResponse);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询用户服务异常：queryUserById, id={}", id, e);
            return null;
        }
    }


    /**
     * 业务版 LoginFormDTO → proto 版 LoginFormDTO。
     */
    private com.tjxt.tjmicroservice.proto.LoginFormDTO convertToProtoLoginForm(
            LoginFormDTO biz) {
        if (biz == null) {
            return com.tjxt.tjmicroservice.proto.LoginFormDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.LoginFormDTO.newBuilder()
                .setType(biz.getType() == null ? 0 : biz.getType())
                .setUsername(biz.getUsername() == null ? "" : biz.getUsername())
                .setCellPhone(biz.getCellPhone() == null ? "" : biz.getCellPhone())
                .setPassword(biz.getPassword() == null ? "" : biz.getPassword())
                .setRememberMe(biz.getRememberMe() != null && biz.getRememberMe())
                .build();
    }

    /**
     * proto 版 LoginUserDTO → 业务版 LoginUserDTO。
     */
    private LoginUserDTO convertToBizLoginUser(
            com.tjxt.tjmicroservice.proto.LoginUserDTO proto) {
        if (proto == null) {
            return null;
        }
        var dto = new LoginUserDTO();
        dto.setUserId(proto.getUserId());
        dto.setRoleId(proto.getRoleId());
        dto.setRememberMe(proto.getRememberMe());
        dto.setType(proto.hasType() ? proto.getType() : null);
        return dto;
    }

    /**
     * proto 版 UserDTO → 业务版 UserDTO。
     */
    private UserDTO convertToBizUser(
            com.tjxt.tjmicroservice.proto.UserDTO proto) {
        if (proto == null) {
            return null;
        }
        var dto = new UserDTO();
        dto.setId(proto.getId());
        dto.setCellPhone(proto.getCellPhone());
        dto.setName(proto.getName());
        dto.setType(proto.getType());
        dto.setRoleId(proto.getRoleId());
        dto.setIcon(proto.getIcon());
        dto.setJob(proto.getJob());
        dto.setIntro(proto.getIntro());
        dto.setPhoto(proto.getPhoto());
        dto.setUsername(proto.getUsername());
        dto.setEmail(proto.getEmail());
        dto.setQq(proto.getQq());
        dto.setProvince(proto.getProvince());
        dto.setCity(proto.getCity());
        dto.setDistrict(proto.getDistrict());
        dto.setGender(proto.getGender());
        return dto;
    }
}
