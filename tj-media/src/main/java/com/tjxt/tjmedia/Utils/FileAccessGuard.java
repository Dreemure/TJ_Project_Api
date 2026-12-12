package com.tjxt.tjmedia.Utils;

import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmedia.Constants.FileErrorInfo;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 文件/媒资删除权限：员工可删全部；其他人只能删自己上传的，无归属的历史数据仅员工可删。
 */
@Component
public class FileAccessGuard {

    /**
     * 校验当前用户能删除归属为 {@code ownerId} 的文件。
     *
     * @param ownerId 上传者用户id，null 表示历史数据或未登录登记
     */
    public void requireDelete(Long ownerId) {
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new ForbiddenException("请先登录");
        }
        if (hasRole(AuthConstants.ROLE_STAFF)) {
            return;
        }
        if (!Objects.equals(ownerId, userId)) {
            throw new ForbiddenException(FileErrorInfo.FILE_DELETE_FORBIDDEN);
        }
    }

    private static boolean hasRole(String role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(role::equals);
    }
}
