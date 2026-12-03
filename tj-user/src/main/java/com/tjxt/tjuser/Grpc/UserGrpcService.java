package com.tjxt.tjuser.Grpc;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjuser.Service.IUserService;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithPhoneRequest;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithPhoneResponse;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithWxOpenidRequest;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithWxOpenidResponse;
import com.tjxt.tjmicroservice.proto.BindWxOpenidRequest;
import com.tjxt.tjmicroservice.proto.BindWxOpenidResponse;
import com.tjxt.tjmicroservice.proto.QueryUserByIdRequest;
import com.tjxt.tjmicroservice.proto.QueryUserByIdsRequest;
import com.tjxt.tjmicroservice.proto.QueryUserDetailRequest;
import com.tjxt.tjmicroservice.proto.QueryUserTypeRequest;
import com.tjxt.tjmicroservice.proto.QueryUserTypeResponse;
import com.tjxt.tjmicroservice.proto.UserListResponse;
import com.tjxt.tjmicroservice.proto.UserServiceGrpc;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/** 用户 gRPC 接口：委托业务层查询并转换协议对象。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserGrpcService extends UserServiceGrpc.UserServiceImplBase {

    private final IUserService userService;

    /**
     * 根据手机号查询用户id
     *
     * @param request 兑换用户IDwith手机号的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void exchangeUserIdWithPhone(ExchangeUserIdWithPhoneRequest request,
                                        StreamObserver<ExchangeUserIdWithPhoneResponse> responseObserver) {
        String phone = request.getPhone();
        try {
            Long userId = userService.exchangeUserIdWithPhone(phone);
            responseObserver.onNext(ExchangeUserIdWithPhoneResponse.newBuilder()
                    // proto3 的 int64 不接受 null，查不到时业务层会抛异常，这里只做拆箱兜底
                    .setUserId(userId == null ? 0L : userId)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "exchangeUserIdWithPhone", phone, e);
        }
    }

    /**
     * 根据微信 openid 查询用户id，查不到时返回 0。
     *
     * @param request 兑换用户IDwith微信OpenID的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void exchangeUserIdWithWxOpenid(ExchangeUserIdWithWxOpenidRequest request,
                                           StreamObserver<ExchangeUserIdWithWxOpenidResponse> responseObserver) {
        try {
            Long userId = userService.exchangeUserIdWithWxOpenid(request.getOpenid());
            responseObserver.onNext(ExchangeUserIdWithWxOpenidResponse.newBuilder()
                    .setUserId(userId == null ? 0L : userId)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "exchangeUserIdWithWxOpenid", "openid", e);
        }
    }

    /**
     * 将微信 openid 绑定到学生账号。
     *
     * @param request 绑定微信OpenID的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void bindWxOpenid(BindWxOpenidRequest request, StreamObserver<BindWxOpenidResponse> responseObserver) {
        try {
            userService.bindWxOpenid(request.getUserId(), request.getOpenid(), request.getUnionid());
            responseObserver.onNext(BindWxOpenidResponse.newBuilder().setBound(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "bindWxOpenid", request.getUserId(), e);
        }
    }

    /**
     * 登录接口：校验账号（密码或验证码）并返回用户id与角色id
     *
     * @param request 查询用户明细的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryUserDetail(QueryUserDetailRequest request,
                                StreamObserver<com.tjxt.tjmicroservice.proto.LoginUserDTO> responseObserver) {
        boolean isStaff = request.getIsStaff();
        try {
            LoginUserDTO detail = userService.queryUserDetail(toBizLoginForm(request.getLoginDTO()), isStaff);
            responseObserver.onNext(toProtoLoginUser(detail));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryUserDetail", "isStaff=" + isStaff, e);
        }
    }

    /**
     * 查询用户类型（1-其他员工，2-普通学员，3-老师）
     *
     * @param request 查询用户类型的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryUserType(QueryUserTypeRequest request,
                              StreamObserver<QueryUserTypeResponse> responseObserver) {
        Long id = request.getId();
        try {
            Integer type = userService.queryUserType(id);
            responseObserver.onNext(QueryUserTypeResponse.newBuilder()
                    .setType(type == null ? 0 : type)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryUserType", id, e);
        }
    }

    /**
     * 根据id批量查询用户信息（空入参返回空列表，不会退化成全表查询）
     *
     * @param request 查询用户byID列表的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryUserByIds(QueryUserByIdsRequest request,
                               StreamObserver<UserListResponse> responseObserver) {
        List<Long> ids = request.getIdsList();
        try {
            if (ids.isEmpty()) {
                responseObserver.onNext(UserListResponse.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            List<UserDTO> users = userService.queryUserByIds(ids);
            UserListResponse.Builder builder = UserListResponse.newBuilder();
            if (users != null) {
                for (UserDTO user : users) {
                    builder.addUsers(toProtoUser(user));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryUserByIds", ids, e);
        }
    }

    /**
     * 根据id查询单个用户信息
     *
     * @param request 查询用户byID的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryUserById(QueryUserByIdRequest request,
                              StreamObserver<com.tjxt.tjmicroservice.proto.UserDTO> responseObserver) {
        Long id = request.getId();
        try {
            responseObserver.onNext(toProtoUser(userService.queryUserById(id)));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryUserById", id, e);
        }
    }

    // 同名 DTO：业务类使用 import，proto 类使用全限定名。

    /**
     * proto 版 LoginFormDTO → 业务版 LoginFormDTO。
     */
    private LoginFormDTO toBizLoginForm(com.tjxt.tjmicroservice.proto.LoginFormDTO proto) {
        if (proto == null) {
            return null;
        }
        LoginFormDTO biz = new LoginFormDTO();
        biz.setType(proto.getType());
        biz.setUsername(proto.getUsername());
        biz.setCellPhone(proto.getCellPhone());
        biz.setPassword(proto.getPassword());
        biz.setRememberMe(proto.getRememberMe());
        return biz;
    }

    /**
     * 业务版 LoginUserDTO → proto 版 LoginUserDTO。
     */
    private com.tjxt.tjmicroservice.proto.LoginUserDTO toProtoLoginUser(LoginUserDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.LoginUserDTO.getDefaultInstance();
        }
        var builder = com.tjxt.tjmicroservice.proto.LoginUserDTO.newBuilder()
                .setUserId(dto.getUserId() == null ? 0L : dto.getUserId())
                .setRoleId(dto.getRoleId() == null ? 0L : dto.getRoleId())
                .setRememberMe(Boolean.TRUE.equals(dto.getRememberMe()));
        if (dto.getType() != null) {
            builder.setType(dto.getType());
        }
        return builder.build();
    }

    /** 转换用户信息，空字段使用 proto 默认值。 */
    private com.tjxt.tjmicroservice.proto.UserDTO toProtoUser(UserDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.UserDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.UserDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setCellPhone(dto.getCellPhone() == null ? "" : dto.getCellPhone())
                .setName(dto.getName() == null ? "" : dto.getName())
                .setType(dto.getType() == null ? 0 : dto.getType())
                .setRoleId(dto.getRoleId() == null ? 0L : dto.getRoleId())
                .setIcon(dto.getIcon() == null ? "" : dto.getIcon())
                .setJob(dto.getJob() == null ? "" : dto.getJob())
                .setIntro(dto.getIntro() == null ? "" : dto.getIntro())
                .setPhoto(dto.getPhoto() == null ? "" : dto.getPhoto())
                .setUsername(dto.getUsername() == null ? "" : dto.getUsername())
                .setEmail(dto.getEmail() == null ? "" : dto.getEmail())
                .setQq(dto.getQq() == null ? "" : dto.getQq())
                .setProvince(dto.getProvince() == null ? "" : dto.getProvince())
                .setCity(dto.getCity() == null ? "" : dto.getCity())
                .setDistrict(dto.getDistrict() == null ? "" : dto.getDistrict())
                .setGender(dto.getGender() == null ? 0 : dto.getGender())
                .build();
    }

    /** 记录失败并返回 gRPC 错误，由客户端处理降级。 */
    private void onError(StreamObserver<?> responseObserver, String method, Object bizKey, Exception e) {
        log.error("gRPC 服务端处理失败：{}, bizKey={}", method, maskSensitive(String.valueOf(bizKey)), e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }

    private String maskSensitive(String value) {
        return value.replaceAll("(1\\d{2})\\d{4}(\\d{4})", "$1****$2");
    }
}
