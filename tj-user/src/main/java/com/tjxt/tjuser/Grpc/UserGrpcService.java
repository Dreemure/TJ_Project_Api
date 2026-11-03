package com.tjxt.tjuser.Grpc;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjuser.Service.IUserService;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithPhoneRequest;
import com.tjxt.tjmicroservice.proto.ExchangeUserIdWithPhoneResponse;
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

/**
 * 用户服务 gRPC 服务端实现（UserService）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code UserServiceImplBase}（它实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。
 * 端口在 {@code user-service.yaml} 的 {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000，默认 11012）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code UserGrpcClient} 负责 proto → 业务 DTO 的转换与降级，
 * 本类负责业务 DTO → proto，**不做降级**（失败就返回 gRPC 错误码，由调用方决定怎么兜底）。</p>
 *
 * <p><b>这 5 个 RPC 是老项目 tj-user 的 5 个 Feign 接口（{@code UserClient}）的等价物</b>，
 * 业务逻辑一律下沉到 {@link IUserService}，本类只做协议转换：
 * 这样 REST 入口与 gRPC 入口共用同一套逻辑，不会跑出两套口径。</p>
 *
 * <p><b>下游调用方</b>：{@code queryUserDetail} 是**登录链路**（tj-auth 的 AccountServiceImpl 调它校验账号），
 * {@code queryUserByIds}/{@code queryUserById} 被 course/learning/exam/media/message 用来回显用户名与头像。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserGrpcService extends UserServiceGrpc.UserServiceImplBase {

    private final IUserService userService;

    /** 根据手机号查询用户id */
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

    /** 登录接口：校验账号（密码或验证码）并返回用户id与角色id */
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

    /** 查询用户类型（1-其他员工，2-普通学员，3-老师） */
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

    /** 根据id批量查询用户信息（空入参返回空列表，不会退化成全表查询） */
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

    /** 根据id查询单个用户信息 */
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

    /* ==================== 协议转换 ==================== */
    /* proto 与业务层有两个同名不同包的类（LoginUserDTO / LoginFormDTO / UserDTO），
       沿用 UserGrpcClient 的约定：业务版用 import，proto 版一律用全限定名引用，避免混淆。 */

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
        return com.tjxt.tjmicroservice.proto.LoginUserDTO.newBuilder()
                .setUserId(dto.getUserId() == null ? 0L : dto.getUserId())
                .setRoleId(dto.getRoleId() == null ? 0L : dto.getRoleId())
                .setRememberMe(Boolean.TRUE.equals(dto.getRememberMe()))
                .build();
    }

    /**
     * 业务版 UserDTO → proto 版 UserDTO。
     * <p>proto3 的标量字段不接受 null（setter 传 null 会拆箱 NPE），所以逐个兜底：
     * 数值型给 0、字符串给空串。调用方（course/learning/exam/media/message）只关心
     * id/name/icon/type 这几个字段，其余留空不影响回显。</p>
     */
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

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     * <p>注意：登录失败（密码错误、用户不存在、端不匹配等）在业务层抛的是
     * {@code BadRequestException} / {@code ForbiddenException} / {@code UnauthorizedException}，
     * 这里统一转成 INTERNAL —— 客户端 {@code UserGrpcClient} 对任何 gRPC 异常都降级返回 null，
     * 由 tj-auth 抛出"登录信息有误"，语义不会丢失。</p>
     *
     * @param bizKey 仅用于日志定位（手机号/id/id 列表/isStaff 等）
     */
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
