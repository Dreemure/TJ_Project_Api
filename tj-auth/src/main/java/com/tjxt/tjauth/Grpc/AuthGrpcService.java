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
 * 认证服务 gRPC 服务端实现（AuthService）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code AuthServiceImplBase}（它实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。
 * 端口在 {@code auth-service.yaml} 的 {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code AuthGrpcClient} 负责 proto → 业务 DTO 的转换与降级，
 * 本类负责业务 DTO/model → proto，**不做降级**（失败就返回 gRPC 错误码，由调用方决定怎么兜底）。
 * 因此这里直接复用 {@code RoleController} 用的同一套业务方法，避免 gRPC 与 REST 两套查询逻辑跑偏。</p>
 *
 * <p><b>权限上下文</b>：REST 侧的 {@code RoleController} 依赖 Spring Security 的 {@code @PreAuthorize}，
 * 那是 Servlet 过滤器链上的能力；gRPC 走的是另一条链路，本类不加方法级鉴权注解，
 * 内部调用的服务调用方之间的可信通道，鉴权由调用方或网关负责。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthGrpcService extends AuthServiceGrpc.AuthServiceImplBase {

    private final IRoleService roleService;

    /** 根据角色id查询角色信息（查不到时返回 RoleDTO 的默认实例，即 id=0、code/name 为空串） */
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

    /** 查询所有角色列表（无数据时返回空列表而不是 null，便于调用方直接遍历） */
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
