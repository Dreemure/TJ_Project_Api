package com.tjxt.tjauth.Grpc;

import com.google.protobuf.Empty;
import com.tjxt.tjauth.Entity.Role;
import com.tjxt.tjauth.Service.IRoleService;
import com.tjxt.tjmicroservice.proto.AuthServiceGrpc;
import com.tjxt.tjmicroservice.proto.ListRolesResponse;
import com.tjxt.tjmicroservice.proto.QueryRoleByIdRequest;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 认证服务 gRPC 入口，复用角色业务层并转换协议对象。
 * <p>失败返回 gRPC 错误，由调用方处理；服务身份由内部调用链校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthGrpcService extends AuthServiceGrpc.AuthServiceImplBase {

    private final IRoleService roleService;

    /**
     * 根据角色id查询角色信息（查不到时返回 RoleDTO 的默认实例，即 id=0、code/name 为空串）
     *
     * @param request 查询角色byID的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryRoleById(QueryRoleByIdRequest request,
                              StreamObserver<com.tjxt.tjmicroservice.proto.RoleDTO> responseObserver) {
        Long id = request.getId();
        try {
            Role role = roleService.getById(id);
            responseObserver.onNext(toProto(role));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryRoleById", id, e);
        }
    }

    /**
     * 查询所有角色列表（无数据时返回空列表而不是 null，便于调用方直接遍历）
     *
     * @param request 空的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void listAllRoles(Empty request,
                             StreamObserver<ListRolesResponse> responseObserver) {
        try {
            List<Role> roles = roleService.list();
            var builder = ListRolesResponse.newBuilder();
            if (roles != null) {
                for (Role role : roles) {
                    builder.addRoles(toProto(role));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "listAllRoles", null, e);
        }
    }

    /**
     * 业务实体 → proto。proto 的标量字段不接受 null，这里逐个兜底，避免拆箱 NPE。
     * <p>业务 DTO（{@code Model.Dto.Auth.RoleDTO}）与 proto 的 {@code RoleDTO} 同名不同包，
     * 沿用 {@code AuthGrpcClient} 的做法：proto 版一律用全限定名，避免与业务版混淆。
     */
    private com.tjxt.tjmicroservice.proto.RoleDTO toProto(Role role) {
        if (role == null) {
            return com.tjxt.tjmicroservice.proto.RoleDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.RoleDTO.newBuilder()
                .setId(role.getId() == null ? 0L : role.getId())
                // proto3 的 string 字段不允许为 null，缺省语义就是空串
                .setCode(role.getCode() == null ? "" : role.getCode())
                .setName(role.getName() == null ? "" : role.getName())
                .build();
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     *
     * @param roleId 仅用于日志定位，listAllRoles 这类无参调用传 null
     */
    private void onError(StreamObserver<?> responseObserver, String method, Long roleId, Exception e) {
        log.error("gRPC 服务端处理失败：{}, roleId={}", method, roleId, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
